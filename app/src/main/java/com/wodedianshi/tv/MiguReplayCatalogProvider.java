package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;
import com.wodedianshi.tv.db.AppDatabase;
import com.wodedianshi.tv.db.BackupSourceEntity;
import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.ChannelListRow;
import com.wodedianshi.tv.db.ReplayRouteEntity;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Imports replay-capable Migu programme IDs from Migu's public channel catalogue.
 *
 * <p>The catalogue supplies channel identity and ProgramID, not proof that a
 * historical media window is playable. Each imported route is still required
 * to produce historical EPG rows and a freshly resolved media URL at playback.</p>
 */
public final class MiguReplayCatalogProvider {
    public static final String FEED_ID = "migu-catalog-v1";
    private static final String TAG = "MyTVMiguReplayCatalog";
    private static final String CATALOG_URL =
            "https://program-sc.miguvideo.com/live/v2/tv-data/1ff892f2b5ab4a79be6e25b69d2f5d05";
    private static final String ROUTE_BASE =
            "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=";
    private static final String PREFS = "migu_replay_catalog";
    private static final long SUCCESS_TTL_MS = 12L * 60L * 60L * 1000L;
    private static final long FAILURE_TTL_MS = 15L * 60L * 1000L;
    private static final int CONNECT_TIMEOUT_MS = 2500;
    private static final int READ_TIMEOUT_MS = 3500;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int PAGE_SIZE = 500;
    private static final Object LOCK = new Object();

    private static final Set<String> TARGET_CATEGORIES;
    static {
        HashSet<String> names = new HashSet<>();
        names.add("央视");
        names.add("卫视");
        names.add("地方");
        TARGET_CATEGORIES = Collections.unmodifiableSet(names);
    }

    private MiguReplayCatalogProvider() {}

    public static final class RefreshResult {
        public final boolean refreshed;
        public final int imported;
        public final int unmatched;
        public final String reason;

        RefreshResult(boolean refreshed, int imported, int unmatched, String reason) {
            this.refreshed = refreshed;
            this.imported = imported;
            this.unmatched = unmatched;
            this.reason = reason == null ? "" : reason;
        }
    }

    private static final class Category {
        final String name;
        final String vomsId;
        Category(String name, String vomsId) {
            this.name = name;
            this.vomsId = vomsId;
        }
    }

    static final class MiguChannel {
        final String name;
        final String programId;
        final String category;
        MiguChannel(String name, String programId, String category) {
            this.name = name;
            this.programId = programId;
            this.category = category;
        }
    }

    /** Called from the replay lookup worker, never from the UI thread. */
    public static RefreshResult refreshIfNeeded(Context context, long nowMillis) {
        if (context == null || nowMillis <= 0L)
            return new RefreshResult(false, 0, 0, "invalid_context_or_time");
        synchronized (LOCK) {
            Context app = context.getApplicationContext();
            SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            long successAt = prefs.getLong("success_at", 0L);
            if (fresh(nowMillis, successAt, SUCCESS_TTL_MS))
                return new RefreshResult(false, 0, 0, "cached");
            long attemptAt = prefs.getLong("attempt_at", 0L);
            if (fresh(nowMillis, attemptAt, FAILURE_TTL_MS))
                return new RefreshResult(false, 0, 0, "retry_backoff");

            prefs.edit().putLong("attempt_at", nowMillis).apply();
            try {
                List<Category> categories = parseCategories(fetchJson(CATALOG_URL));
                if (categories.isEmpty())
                    throw new IllegalStateException("Migu category catalogue is empty");

                ExecutorService pool = Executors.newFixedThreadPool(3);
                ArrayList<Future<List<MiguChannel>>> futures = new ArrayList<>();
                ArrayList<Category> requested = new ArrayList<>();
                try {
                    for (Category category : categories) {
                        if (!TARGET_CATEGORIES.contains(category.name)) continue;
                        requested.add(category);
                        futures.add(pool.submit(() -> parseChannels(
                                fetchJson("https://program-sc.miguvideo.com/live/v2/tv-data/"
                                        + category.vomsId), category.name)));
                    }
                    if (requested.isEmpty())
                        throw new IllegalStateException("Migu catalogue has no CCTV/satellite/local categories");

                    LinkedHashMap<String, MiguChannel> channelsByProgram = new LinkedHashMap<>();
                    for (int i = 0; i < futures.size(); i++) {
                        List<MiguChannel> categoryChannels =
                                futures.get(i).get(7L, TimeUnit.SECONDS);
                        for (MiguChannel channel : categoryChannels) {
                            if (!channelsByProgram.containsKey(channel.programId))
                                channelsByProgram.put(channel.programId, channel);
                        }
                    }
                    List<ReplayRouteEntity> routes = mapToChinaChannels(
                            app, new ArrayList<>(channelsByProgram.values()), nowMillis);
                    if (routes.isEmpty()) {
                        prefs.edit().putLong("attempt_at", nowMillis).apply();
                        return new RefreshResult(false, 0, channelsByProgram.size(),
                                "no_unambiguous_china_channel_matches");
                    }

                    AppDatabase database = RoomDatabaseProvider.get(app);
                    database.runInTransaction(() -> {
                        database.replayRouteDao().clearFeed(FEED_ID);
                        database.replayRouteDao().upsert(routes);
                    });
                    prefs.edit().putLong("success_at", nowMillis)
                            .putLong("attempt_at", nowMillis).apply();
                    int unmatched = Math.max(0, channelsByProgram.size() - routes.size());
                    android.util.Log.i(TAG, "catalogue imported=" + routes.size()
                            + " unmatchedOrAmbiguous=" + unmatched
                            + " channels=" + channelsByProgram.size());
                    return new RefreshResult(true, routes.size(), unmatched, "ok");
                } finally {
                    pool.shutdownNow();
                }
            } catch (Exception failure) {
                android.util.Log.w(TAG, "Migu replay catalogue refresh failed: "
                        + failure.getClass().getSimpleName());
                return new RefreshResult(false, 0, 0,
                        failure.getClass().getSimpleName());
            }
        }
    }

    private static boolean fresh(long now, long timestamp, long ttl) {
        return timestamp > 0L && now >= timestamp && now - timestamp < ttl;
    }

    static List<Category> parseCategories(String json) {
        if (empty(json)) return Collections.emptyList();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject body = root.optJSONObject("body");
            JSONArray liveList = body == null ? null : body.optJSONArray("liveList");
            if (liveList == null) return Collections.emptyList();
            ArrayList<Category> result = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            for (int i = 0; i < liveList.length(); i++) {
                JSONObject item = liveList.optJSONObject(i);
                if (item == null) continue;
                String name = clean(item.optString("name", ""));
                String vomsId = clean(item.optString("vomsID", ""));
                if (!TARGET_CATEGORIES.contains(name) || !vomsId.matches("[A-Za-z0-9_-]{1,128}")
                        || !seen.add(name)) continue;
                result.add(new Category(name, vomsId));
            }
            return Collections.unmodifiableList(result);
        } catch (org.json.JSONException malformed) {
            return Collections.emptyList();
        }
    }

    static List<MiguChannel> parseChannels(String json, String category) {
        if (empty(json) || empty(category)) return Collections.emptyList();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject body = root.optJSONObject("body");
            JSONArray dataList = body == null ? null : body.optJSONArray("dataList");
            if (dataList == null) return Collections.emptyList();
            ArrayList<MiguChannel> result = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            for (int i = 0; i < dataList.length(); i++) {
                JSONObject item = dataList.optJSONObject(i);
                if (item == null) continue;
                String name = clean(item.optString("name", ""));
                String programId = clean(item.optString("pID", ""));
                if (empty(name) || !programId.matches("[0-9]{3,20}") || !seen.add(programId))
                    continue;
                result.add(new MiguChannel(name, programId, category));
            }
            return Collections.unmodifiableList(result);
        } catch (org.json.JSONException malformed) {
            return Collections.emptyList();
        }
    }

    private static List<ReplayRouteEntity> mapToChinaChannels(Context context,
            List<MiguChannel> miguChannels, long fetchedAt) {
        AppDatabase database = RoomDatabaseProvider.get(context);
        LinkedHashMap<String, ChannelListRow> index = new LinkedHashMap<>();
        int offset = 0;
        while (true) {
            List<ChannelListRow> page = database.channelDao()
                    .getAllChannelListPage(PAGE_SIZE, offset);
            if (page == null || page.isEmpty()) break;
            for (ChannelListRow row : page) {
                if (row == null || empty(row.id)) continue;
                addIndex(index, row, row.name);
                addIndex(index, row, row.tvgName);
                addIndex(index, row, row.tvgId);
            }
            if (page.size() < PAGE_SIZE) break;
            offset += page.size();
        }

        LinkedHashMap<String, ReplayRouteEntity> routes = new LinkedHashMap<>();
        for (MiguChannel migu : miguChannels) {
            String key = normalizeChannelName(migu.name);
            if (key.isEmpty()) continue;
            LinkedHashMap<String, ChannelListRow> candidates = new LinkedHashMap<>();
            ChannelListRow exact = index.get(key);
            if (exact != null) candidates.put(exact.id, exact);
            // The index stores the first row for a key; inspect the full catalogue
            // for duplicate scoped rows so ambiguous channel ownership fails closed.
            for (ChannelListRow row : allRowsForKey(context, key)) {
                if (row != null && !empty(row.id)) candidates.put(row.id, row);
            }
            ChannelListRow matched = null;
            for (ChannelListRow candidate : candidates.values()) {
                ChannelEntity entity = database.channelDao().getChannelById(candidate.id);
                if (entity == null || !isChinaScoped(database, entity)) continue;
                if (matched != null) {
                    matched = null;
                    break;
                }
                matched = candidate;
            }
            if (matched == null) continue;

            ChannelEntity entity = database.channelDao().getChannelById(matched.id);
            String providerId = empty(entity.tvgId) ? "migu:" + migu.programId : clean(entity.tvgId);
            String channelKey = !empty(entity.tvgId) ? clean(entity.tvgId)
                    : (!empty(entity.tvgName) ? clean(entity.tvgName) : clean(entity.name));
            String sourceUrl = ROUTE_BASE + migu.programId;
            ReplayRouteEntity route = new ReplayRouteEntity(FEED_ID, channelKey,
                    providerId, sourceUrl, "7", migu.category, "", "", "",
                    "1", "1", 100, fetchedAt);
            routes.put(entity.id + "|" + migu.programId, route);
        }
        return Collections.unmodifiableList(new ArrayList<>(routes.values()));
    }

    /*
     * Returns every row whose name/tvgName/tvgId has the requested normalized
     * identity. This deliberately avoids selecting the first of duplicate
     * China/global catalogue partitions.
     */
    private static List<ChannelListRow> allRowsForKey(Context context, String key) {
        AppDatabase database = RoomDatabaseProvider.get(context);
        ArrayList<ChannelListRow> result = new ArrayList<>();
        int offset = 0;
        while (true) {
            List<ChannelListRow> page = database.channelDao()
                    .getAllChannelListPage(PAGE_SIZE, offset);
            if (page == null || page.isEmpty()) break;
            for (ChannelListRow row : page) {
                if (row != null && (key.equals(normalizeChannelName(row.name))
                        || key.equals(normalizeChannelName(row.tvgName))
                        || key.equals(normalizeChannelName(row.tvgId)))) result.add(row);
            }
            if (page.size() < PAGE_SIZE) break;
            offset += page.size();
        }
        return result;
    }

    private static void addIndex(Map<String, ChannelListRow> index,
            ChannelListRow row, String value) {
        String key = normalizeChannelName(value);
        if (!key.isEmpty() && !index.containsKey(key)) index.put(key, row);
    }

    static String normalizeChannelName(String value) {
        String text = clean(value).toLowerCase(Locale.ROOT)
                .replaceAll("[\\s_\\-—–·・（）()\\[\\]【】]", "");
        text = text.replace("超高清", "").replace("超清", "")
                .replace("高清", "").replace("标清", "");
        if (text.matches("cctv4欧洲.*")) return "cctv4europe";
        if (text.matches("cctv4美洲.*")) return "cctv4america";
        java.util.regex.Matcher cctv = java.util.regex.Pattern
                .compile("^cctv(1[0-5]|17|[1-9])(\\+?)(?:综合|中文国际|新闻|体育赛事|体育|纪录|纪录片|少儿|农业农村|军事农业|戏曲|风云剧场|风云音乐|世界地理|高尔夫网球|怀旧剧场|女性时尚|兵器科技|第一剧场|电视指南|(?:hd))?.*$")
                .matcher(text);
        if (cctv.matches()) return "cctv" + cctv.group(1) + cctv.group(2);
        return text;
    }

    private static boolean isChinaScoped(AppDatabase database, ChannelEntity channel) {
        if (containsChinaScope(channel.channelScopesJson)) return true;
        List<BackupSourceEntity> sources =
                database.channelDao().getBackupSourcesForChannel(channel.id);
        if (sources != null) {
            for (BackupSourceEntity source : sources) {
                if (source != null && containsChinaScope(source.scopesJson)) return true;
            }
        }
        return false;
    }

    private static boolean containsChinaScope(String json) {
        if (empty(json)) return false;
        try {
            JSONArray scopes = new JSONArray(json);
            for (int i = 0; i < scopes.length(); i++) {
                if ("china".equalsIgnoreCase(clean(scopes.optString(i, "")))) return true;
            }
        } catch (org.json.JSONException ignored) {
            return false;
        }
        return false;
    }

    private static String fetchJson(String endpoint) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "MyTV/4.25 replay catalogue");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK)
                throw new java.io.IOException("Migu catalogue HTTP " + status);
            try (InputStream input = connection.getInputStream();
                    ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_RESPONSE_BYTES)
                        throw new java.io.IOException("Migu catalogue response too large");
                    output.write(buffer, 0, count);
                }
                return output.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
    private static boolean empty(String value) { return clean(value).isEmpty(); }
}
