package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;
import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * On-demand historical EPG bridge for already-resolved Migu CDN sources.
 *
 * <p>Only source URLs that pass MiguReplayPolicy's exact host + ProgramID
 * checks are queried. The official programme catalogue is metadata only;
 * returned rows are joined to the exact Room channel and source TVG identity.
 * This class does not resolve, sign, decrypt or unlock the media stream.</p>
 */
public final class MiguReplayEpgProvider {
    private static final String TAG = "MyTVMiguReplayEPG";
    private static final String API =
            "https://program-sc.miguvideo.com/live/v2/tv-programs-data/";
    private static final int CONNECT_TIMEOUT_MS = 4500;
    private static final int READ_TIMEOUT_MS = 5500;
    // CNTV is only an EPG fallback; cap its first attempt so Migu can still
    // be tried within the bounded per-day replay lookup budget.
    private static final int CNTV_CONNECT_TIMEOUT_MS = 1500;
    private static final int CNTV_READ_TIMEOUT_MS = 2000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    // Seven rolling days plus the EPG correction margins can touch ten China calendar dates.
    private static final int MAX_DAYS_PER_LOOKUP = 10;
    static final int MAX_CONCURRENT_DAYS = 5;
    static final long PER_DAY_TIMEOUT_SECONDS = 17L;
    static final long LOOKUP_TIMEOUT_MS = 40000L;

    /** Conservative upper bound for the bounded date-fetch waves. */
    static long worstCaseLookupMillis(int dayCount) {
        if (dayCount <= 0) return 0L;
        long waves = (dayCount + MAX_CONCURRENT_DAYS - 1L) / MAX_CONCURRENT_DAYS;
        return waves * PER_DAY_TIMEOUT_SECONDS * 1000L;
    }
    private static final long CACHE_MILLIS = 4L * 60L * 60L * 1000L;
    // Empty/zero-row responses are not proof that the channel has no history.
    // Retry them quickly instead of suppressing replay discovery for four hours.
    static final long EMPTY_CACHE_MILLIS = 15L * 60L * 1000L;

    static boolean isFreshCacheEntry(long nowMillis, long cachedAtMillis, long ttlMillis) {
        return cachedAtMillis > 0L && nowMillis >= cachedAtMillis
                && nowMillis - cachedAtMillis < ttlMillis;
    }

    static boolean isDayCacheFresh(long nowMillis, long dataCachedAtMillis,
            long emptyCachedAtMillis) {
        return isFreshCacheEntry(nowMillis, dataCachedAtMillis, CACHE_MILLIS)
                || isFreshCacheEntry(nowMillis, emptyCachedAtMillis, EMPTY_CACHE_MILLIS);
    }

    private MiguReplayEpgProvider() {}

    /** Fetches missing/stale Migu programme rows before the Room window is read. */
    public static int refreshWindow(Context context, String canonicalChannelId,
            List<ReplayProgrammeCatalog.SourceRoute> routes,
            long windowStartMillis, long windowEndMillis, long nowMillis) {
        if (context == null || empty(canonicalChannelId) || routes == null
                || windowEndMillis <= windowStartMillis || nowMillis <= 0L) return 0;

        List<String> days = chinaDays(windowStartMillis, windowEndMillis);
        if (days.isEmpty()) return 0;
        ChannelEntity channel = RoomDatabaseProvider.get(context.getApplicationContext())
                .channelDao().getChannelById(canonicalChannelId);
        String cntvCode = cntvChannelCode(channel == null ? "" : channel.name,
                channel == null ? "" : channel.tvgName);
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences("mytv", Context.MODE_PRIVATE);

        // EPG discovery is independent from replay-route recognition. When a
        // CCTV channel has no recognized Migu CDN ProgramID, still query CNTV
        // using the channel's exact TVG identity (or an explicitly mapped
        // China-scoped route identity). This publishes programme metadata only;
        // it does not manufacture a playable catch-up route.
        boolean hasMiguReplayRoute = false;
        for (ReplayProgrammeCatalog.SourceRoute route : routes) {
            if (route != null && route.scopes != null && route.scopes.contains("china")
                    && MiguReplayPolicy.isMiguReplayRoute(route.url, route.replay)
                    && !empty(MiguReplayPolicy.programIdFromUrl(route.url))) {
                hasMiguReplayRoute = true;
                break;
            }
        }
        if (cntvCode != null && !hasMiguReplayRoute) {
            return refreshCntvOnly(context.getApplicationContext(), canonicalChannelId,
                    channel, routes, days, windowStartMillis, windowEndMillis, nowMillis, prefs);
        }

        Set<String> visited = new HashSet<>();
        int published = 0;
        // Ten China calendar dates (seven rolling days plus EPG correction
        // margins) must finish within the UI's 40s lookup budget. Five bounded
        // workers process the dates in two waves; this also leaves time for a
        // CNTV miss to fall back to the Migu programme endpoint.
        ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_DAYS);
        try {
            for (ReplayProgrammeCatalog.SourceRoute route : routes) {
                if (route == null || route.scopes == null || !route.scopes.contains("china")
                        || !MiguReplayPolicy.isMiguReplayRoute(route.url, route.replay))
                    continue;
                String programId = MiguReplayPolicy.programIdFromUrl(route.url);
                String providerChannelId = clean(route.replay.tvgId);
                if (empty(programId) || empty(providerChannelId)) continue;
                String identity = programId + "|" + providerChannelId;
                if (!visited.add(identity)) continue;

                String feedId = (cntvCode == null ? "migu-" : "cntv-")
                        + feedId(canonicalChannelId, programId, providerChannelId);
                String cachePrefix = "migu_replay_epg_" + feedId + "_";
                HashSet<String> keepCacheKeys = new HashSet<>();
                ArrayList<String> missingDays = new ArrayList<>();
                for (String day : days) {
                    String dataKey = cachePrefix + day + "_data";
                    String emptyKey = cachePrefix + day + "_empty";
                    keepCacheKeys.add(dataKey);
                    keepCacheKeys.add(emptyKey);
                    long dataCachedAt = prefs.getLong(dataKey, 0L);
                    long emptyCachedAt = prefs.getLong(emptyKey, 0L);
                    if (!isDayCacheFresh(nowMillis, dataCachedAt, emptyCachedAt))
                        missingDays.add(day);
                }
                // Keep only the currently relevant China-date window per route.
                SharedPreferences.Editor prune = prefs.edit();
                boolean pruned = false;
                for (String key : prefs.getAll().keySet()) {
                    if (key.startsWith(cachePrefix) && !keepCacheKeys.contains(key)) {
                        prune.remove(key);
                        pruned = true;
                    }
                }
                if (pruned) prune.apply();
                if (missingDays.isEmpty()) {
                    // A successful empty response for one ProgramID must not hide
                    // another ranked Migu backup route for the same canonical channel.
                    // Reuse this route only when its provider identity has cached rows
                    // in the requested window; otherwise continue to the next route.
                    boolean hasCachedRows = false;
                    for (EpgProgrammeEntity row : EpgProgrammeStore.readWindow(
                            context.getApplicationContext(), canonicalChannelId,
                            windowStartMillis, windowEndMillis)) {
                        if (row != null && providerChannelId.equals(row.providerChannelId)) {
                            hasCachedRows = true;
                            break;
                        }
                    }
                    if (hasCachedRows) break;
                    continue;
                }

                // Only the highest-ranked Migu route is needed to obtain the
                // programme catalogue for this channel. Keep the request bounded
                // and avoid burst-querying every duplicate backup URL.
                ArrayList<Future<DayResult>> pending = new ArrayList<>();
                for (String day : missingDays) {
                    final String requestedDay = day;
                    pending.add(pool.submit(() -> fetchDayWithFallback(programId, cntvCode,
                            requestedDay, feedId, canonicalChannelId, providerChannelId,
                            windowStartMillis, windowEndMillis, nowMillis)));
                }

                ArrayList<EpgProgrammeEntity> rows = new ArrayList<>();
                ArrayList<String> completedDays = new ArrayList<>();
                ArrayList<String> emptyDays = new ArrayList<>();
                for (int i = 0; i < pending.size(); i++) {
                    Future<DayResult> future = pending.get(i);
                    String requestedDay = missingDays.get(i);
                    try {
                        // One date can include a bounded CNTV attempt plus Migu
                        // fallback. Five workers keep ten dates within two waves.
                        DayResult result = future.get(PER_DAY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        if (result.success) {
                            if (result.rows.isEmpty()) emptyDays.add(requestedDay);
                            else {
                                completedDays.add(requestedDay);
                                rows.addAll(result.rows);
                            }
                        }
                        android.util.Log.i(TAG, "history day=" + requestedDay
                                + " programId=" + programId
                                + " http=" + result.httpStatus
                                + " result=" + result.diagnostic
                                + " rows=" + result.rows.size());
                    } catch (Exception dayFailure) {
                        future.cancel(true);
                        android.util.Log.w(TAG, "history day=" + requestedDay
                                + " programId=" + programId
                                + " result=" + (dayFailure instanceof java.util.concurrent.TimeoutException
                                        ? "timeout" : dayFailure.getClass().getSimpleName()));
                    }
                }

                if (!rows.isEmpty()) {
                    try {
                        published += EpgProgrammeStore.upsertProviderProgrammes(
                                context.getApplicationContext(), rows);
                    } catch (RuntimeException storeFailure) {
                        android.util.Log.w(TAG, "Migu EPG rows were rejected", storeFailure);
                        continue;
                    }
                }
                // Cache real programme days for four hours, but cache a valid empty
                // response for only fifteen minutes. A transient empty provider response
                // must not hide a channel's replay list for the full positive-cache TTL.
                SharedPreferences.Editor editor = prefs.edit();
                for (String day : completedDays) {
                    editor.putLong(cachePrefix + day + "_data", nowMillis);
                    editor.remove(cachePrefix + day + "_empty");
                }
                for (String day : emptyDays) {
                    editor.putLong(cachePrefix + day + "_empty", nowMillis);
                    editor.remove(cachePrefix + day + "_data");
                }
                editor.apply();
                android.util.Log.i(TAG, "channel=" + canonicalChannelId
                        + " programId=" + programId + " days=" + missingDays.size()
                        + " completed=" + completedDays.size()
                        + " rows=" + rows.size() + " published=" + published);
                // If this provider ID is completely unavailable, or its EPG
                // contains no programme rows in the requested window, try the next
                // ranked exact Migu backup route. Once real rows are present, keep
                // this provider identity and retry only missing dates later.
                if (!completedDays.isEmpty() && !rows.isEmpty()) break;
            }
        } finally {
            pool.shutdownNow();
        }
        return published;
    }

    /**
     * Fetches CNTV programme metadata without requiring a Migu CDN route.
     * The provider TVG identity is taken from an explicit China-scoped route
     * mapping when available, otherwise from the canonical channel's TVG ID.
     * Rows remain metadata-only until ReplayProgrammeCandidatePolicy finds an
     * independently valid, exact-owned catch-up route.
     */
    private static int refreshCntvOnly(Context context, String canonicalChannelId,
            ChannelEntity channel, List<ReplayProgrammeCatalog.SourceRoute> routes,
            List<String> days, long windowStartMillis, long windowEndMillis,
            long nowMillis, SharedPreferences prefs) {
        String code = cntvChannelCode(channel == null ? "" : channel.name,
                channel == null ? "" : channel.tvgName);
        if (empty(code) || days == null || days.isEmpty()) return 0;

        LinkedHashSet<String> providerIds = new LinkedHashSet<>();
        if (routes != null) {
            for (ReplayProgrammeCatalog.SourceRoute route : routes) {
                if (route == null || route.scopes == null || !route.scopes.contains("china")
                        || route.replay == null || empty(route.replay.tvgId)) continue;
                providerIds.add(clean(route.replay.tvgId));
            }
        }
        if (providerIds.isEmpty() && channel != null && !empty(channel.tvgId)) {
            providerIds.add(clean(channel.tvgId));
        }
        if (providerIds.isEmpty()) {
            // Keep EPG discovery independent of replay-route metadata. This
            // synthetic identity is metadata-only and cannot match a real route.
            providerIds.add(cntvMetadataIdentity(channel == null ? "" : channel.tvgId, code));
        }

        int published = 0;
        ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_DAYS);
        try {
            for (String providerChannelId : providerIds) {
                String feedId = "cntv-" + feedId(canonicalChannelId, code, providerChannelId);
                String cachePrefix = "migu_replay_epg_" + feedId + "_";
                HashSet<String> keepKeys = new HashSet<>();
                ArrayList<String> missingDays = new ArrayList<>();
                for (String day : days) {
                    String dataKey = cachePrefix + day + "_data";
                    String emptyKey = cachePrefix + day + "_empty";
                    keepKeys.add(dataKey);
                    keepKeys.add(emptyKey);
                    long dataCachedAt = prefs.getLong(dataKey, 0L);
                    long emptyCachedAt = prefs.getLong(emptyKey, 0L);
                    if (!isDayCacheFresh(nowMillis, dataCachedAt, emptyCachedAt))
                        missingDays.add(day);
                }
                SharedPreferences.Editor prune = prefs.edit();
                boolean pruned = false;
                for (String key : prefs.getAll().keySet()) {
                    if (key.startsWith(cachePrefix) && !keepKeys.contains(key)) {
                        prune.remove(key);
                        pruned = true;
                    }
                }
                if (pruned) prune.apply();
                if (missingDays.isEmpty()) {
                    boolean cachedRows = false;
                    for (EpgProgrammeEntity row : EpgProgrammeStore.readWindow(
                            context, canonicalChannelId, windowStartMillis, windowEndMillis)) {
                        if (row != null && providerChannelId.equals(row.providerChannelId)
                                && feedId.equals(row.feedId)) {
                            cachedRows = true;
                            break;
                        }
                    }
                    if (cachedRows) break;
                    continue;
                }

                ArrayList<Future<DayResult>> pending = new ArrayList<>();
                for (String day : missingDays) {
                    final String requestedDay = day;
                    pending.add(pool.submit(() -> fetchCntvDay(code, requestedDay, feedId,
                            canonicalChannelId, providerChannelId, windowStartMillis,
                            windowEndMillis, nowMillis)));
                }
                ArrayList<EpgProgrammeEntity> rows = new ArrayList<>();
                ArrayList<String> completedDays = new ArrayList<>();
                ArrayList<String> emptyDays = new ArrayList<>();
                for (int i = 0; i < pending.size(); i++) {
                    try {
                        DayResult result = pending.get(i).get(
                                PER_DAY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        if (result.success) {
                            if (result.rows.isEmpty()) emptyDays.add(missingDays.get(i));
                            else {
                                completedDays.add(missingDays.get(i));
                                rows.addAll(result.rows);
                            }
                        }
                        android.util.Log.i(TAG, "CNTV independent day=" + missingDays.get(i)
                                + " code=" + code + " http=" + result.httpStatus
                                + " result=" + result.diagnostic + " rows=" + result.rows.size());
                    } catch (Exception failure) {
                        pending.get(i).cancel(true);
                        android.util.Log.w(TAG, "CNTV independent day=" + missingDays.get(i)
                                + " code=" + code + " result="
                                + failure.getClass().getSimpleName());
                    }
                }
                if (!rows.isEmpty()) {
                    try {
                        published += EpgProgrammeStore.upsertProviderProgrammes(context, rows);
                    } catch (RuntimeException storeFailure) {
                        android.util.Log.w(TAG, "CNTV independent EPG rows were rejected",
                                storeFailure);
                        continue;
                    }
                }
                SharedPreferences.Editor cache = prefs.edit();
                for (String day : completedDays) {
                    cache.putLong(cachePrefix + day + "_data", nowMillis);
                    cache.remove(cachePrefix + day + "_empty");
                }
                for (String day : emptyDays) {
                    cache.putLong(cachePrefix + day + "_empty", nowMillis);
                    cache.remove(cachePrefix + day + "_data");
                }
                cache.apply();
                android.util.Log.i(TAG, "CNTV independent channel=" + canonicalChannelId
                        + " code=" + code + " providerTvgId=" + providerChannelId
                        + " days=" + missingDays.size() + " completed=" + completedDays.size()
                        + " rows=" + rows.size() + " published=" + published);
                if (!completedDays.isEmpty() && !rows.isEmpty()) break;
            }
        } finally {
            pool.shutdownNow();
        }
        return published;
    }

    static List<EpgProgrammeEntity> parseResponse(String json, String feedId,
            String channelId, String providerChannelId, long fetchedAt,
            long windowStartMillis, long windowEndMillis) {
        if (empty(json) || empty(feedId) || empty(channelId) || empty(providerChannelId)
                || fetchedAt <= 0L || windowEndMillis <= windowStartMillis)
            return Collections.emptyList();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject body = root.optJSONObject("body");
            JSONArray programs = body == null ? null : body.optJSONArray("program");
            if (programs == null || programs.length() == 0) return Collections.emptyList();
            ArrayList<EpgProgrammeEntity> result = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            // The provider may split a channel's schedule across multiple program
            // blocks. Read every content array; do not silently discard blocks after 0.
            for (int p = 0; p < programs.length(); p++) {
                JSONObject block = programs.optJSONObject(p);
                JSONArray items = block == null ? null : block.optJSONArray("content");
                if (items == null) continue;
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.optJSONObject(i);
                    if (item == null) continue;
                    String title = clean(item.optString("contName", ""));
                    long start = readTimestamp(item.opt("startTime"));
                    long end = readTimestamp(item.opt("endTime"));
                    if (empty(title) || start <= 0L || end <= start
                            || start >= windowEndMillis || end <= windowStartMillis) continue;
                    String key = start + "|" + end + "|" + title;
                    if (!seen.add(key)) continue;
                    result.add(new EpgProgrammeEntity(feedId, channelId, providerChannelId,
                            start, end, title, "", fetchedAt));
                }
            }
            return Collections.unmodifiableList(result);
        } catch (org.json.JSONException malformed) {
            android.util.Log.w(TAG, "Migu EPG response was not valid programme JSON");
            return Collections.emptyList();
        }
    }

    /**
     * CCTV uses the official CNTV EPG endpoint where available; the media route
     * remains the exact Migu CDN source. Other Migu channels continue to use
     * Migu's own programme API. If CNTV has no rows for a date, try Migu before
     * accepting an empty day so one provider's coverage gap does not hide another.
     */
    private static DayResult fetchDayWithFallback(String programId, String cntvCode,
            String day, String feedId, String channelId, String providerChannelId,
            long windowStart, long windowEnd, long fetchedAt) {
        DayResult migu = fetchDay(programId, day, feedId, channelId, providerChannelId,
                windowStart, windowEnd, fetchedAt);
        if (empty(cntvCode)) return migu;
        if (migu != null && migu.success && !migu.rows.isEmpty()) return migu;

        // Migu is the primary programme source. CNTV is a metadata fallback
        // only when Migu returns no usable programme rows; it never creates a
        // replay URL or bypasses exact route validation.
        DayResult cntv = fetchCntvDay(cntvCode, day, feedId, channelId,
                providerChannelId, windowStart, windowEnd, fetchedAt);
        return preferMiguThenCntv(migu, cntv);
    }

    static DayResult preferMiguThenCntv(DayResult migu, DayResult cntv) {
        if (migu != null && migu.success && !migu.rows.isEmpty()) return migu;
        if (cntv != null && cntv.success && !cntv.rows.isEmpty()) return cntv;
        if (migu != null && migu.success) return migu;
        if (cntv != null && cntv.success) return cntv;
        return migu != null ? migu : cntv;
    }

    static String cntvMetadataIdentity(String channelTvgId, String code) {
        String exact = clean(channelTvgId);
        return empty(exact) ? "cntv:" + clean(code) : exact;
    }

    /** Exact CCTV programme identity map; no fuzzy channel-name matching. */
    static String cntvChannelCode(String name, String tvgName) {
        String value = (clean(name) + " " + clean(tvgName))
                .toUpperCase(Locale.ROOT).replaceAll("[\\s_-]", "");
        if (value.contains("CCTV4欧洲")) return "cctveurope";
        if (value.contains("CCTV4美洲")) return "cctvamerica";
        if (value.contains("CCTV5+")) return "cctv5plus";
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("CCTV(1[0-5]|17|[1-9])").matcher(value);
        if (!matcher.find()) return null;
        String number = matcher.group(1);
        switch (number) {
            case "9": return "cctvjilu";
            case "14": return "cctvchild";
            default: return "cctv" + number;
        }
    }

    static List<EpgProgrammeEntity> parseCntvResponse(String json, String code,
            String feedId, String channelId, String providerChannelId, long fetchedAt,
            long windowStartMillis, long windowEndMillis) {
        if (empty(json) || empty(code) || empty(feedId) || empty(channelId)
                || empty(providerChannelId) || fetchedAt <= 0L
                || windowEndMillis <= windowStartMillis) return Collections.emptyList();
        try {
            JSONObject root = parseCntvRoot(json);
            JSONArray items = cntvProgrammeArray(root, code);
            if (items == null) return Collections.emptyList();
            ArrayList<EpgProgrammeEntity> result = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                String title = clean(item.optString("t",
                        item.optString("title", item.optString("name", ""))));
                long start = readTimestamp(item.has("st") ? item.opt("st")
                        : item.opt("startTime"));
                long end = readTimestamp(item.has("et") ? item.opt("et")
                        : item.opt("endTime"));
                if (empty(title) || start <= 0L || end <= start
                        || start >= windowEndMillis || end <= windowStartMillis) continue;
                String key = start + "|" + end + "|" + title;
                if (!seen.add(key)) continue;
                result.add(new EpgProgrammeEntity(feedId, channelId, providerChannelId,
                        start, end, title, "", fetchedAt));
            }
            return Collections.unmodifiableList(result);
        } catch (org.json.JSONException malformed) {
            android.util.Log.w(TAG, "CNTV EPG response was not valid programme JSON");
            return Collections.emptyList();
        }
    }

    private static JSONObject parseCntvRoot(String response) throws org.json.JSONException {
        String body = clean(response);
        if (!body.startsWith("{")) {
            int first = body.indexOf('{');
            int last = body.lastIndexOf('}');
            if (first < 0 || last <= first) throw new org.json.JSONException("CNTV JSONP body missing");
            body = body.substring(first, last + 1);
        }
        return new JSONObject(body);
    }

    private static JSONArray cntvProgrammeArray(JSONObject root, String code) {
        if (root == null || empty(code)) return null;
        JSONObject legacyChannel = root.optJSONObject(code);
        JSONArray legacy = legacyChannel == null ? null : legacyChannel.optJSONArray("program");
        if (legacy != null) return legacy;
        JSONObject data = root.optJSONObject("data");
        JSONObject modernChannel = data == null ? null : data.optJSONObject(code);
        return modernChannel == null ? null : modernChannel.optJSONArray("list");
    }

    private static DayResult fetchCntvDay(String code, String day, String feedId,
            String channelId, String providerChannelId, long windowStart, long windowEnd,
            long fetchedAt) {
        String encodedCode;
        try {
            encodedCode = java.net.URLEncoder.encode(code, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            return new DayResult(false, Collections.emptyList(), -1, "cntv_encoding_error");
        }
        String[] endpoints = new String[] {
            "https://api.cntv.cn/epg/getEpgInfoByChannelNew?c=" + encodedCode
                    + "&serviceId=tvcctv&d=" + day,
            "https://api.cntv.cn/epg/epginfo?c=" + encodedCode
                    + "&d=" + day + "&serviceId=tvcctv"
        };
        DayResult lastResult = null;
        for (int endpointIndex = 0; endpointIndex < endpoints.length; endpointIndex++) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(endpoints[endpointIndex]).openConnection();
                connection.setConnectTimeout(CNTV_CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(CNTV_READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Accept", "application/json, text/javascript, */*");
                connection.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                connection.setRequestProperty("Referer", "https://tv.cctv.com/");
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_OK) {
                    lastResult = new DayResult(false, Collections.emptyList(), status,
                            "cntv_endpoint_" + endpointIndex + "_http_error");
                    continue;
                }
                String response = readBounded(connection.getInputStream());
                JSONObject root = parseCntvRoot(response);
                JSONArray items = cntvProgrammeArray(root, code);
                List<EpgProgrammeEntity> rows = parseCntvResponse(response, code, feedId,
                        channelId, providerChannelId, fetchedAt, windowStart, windowEnd);
                android.util.Log.i(TAG, "CNTV response channel=" + code + " day=" + day
                        + " endpoint=" + endpointIndex + " bytes="
                        + response.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                        + " list=" + (items == null ? -1 : items.length())
                        + " parsed=" + rows.size());
                if (!rows.isEmpty()) {
                    return new DayResult(true, rows, status,
                            "cntv_endpoint_" + endpointIndex + "_ok");
                }
                lastResult = items == null
                        ? new DayResult(false, Collections.emptyList(), status,
                                "cntv_endpoint_" + endpointIndex + "_schema_mismatch")
                        : new DayResult(true, Collections.emptyList(), status,
                                "cntv_endpoint_" + endpointIndex + "_empty");
            } catch (Exception endpointFailure) {
                lastResult = new DayResult(false, Collections.emptyList(), -1,
                        "cntv_endpoint_" + endpointIndex + "_"
                                + endpointFailure.getClass().getSimpleName());
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        return lastResult == null
                ? new DayResult(false, Collections.emptyList(), -1, "cntv_no_endpoint_result")
                : lastResult;
    }

    private static DayResult fetchDay(String programId, String day, String feedId,
            String channelId, String providerChannelId, long windowStart, long windowEnd,
            long fetchedAt) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(API + programId + "/" + day);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "MyTV/4.0 replay EPG");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK)
                return new DayResult(false, Collections.emptyList(), status, "http_error");
            String response = readBounded(connection.getInputStream());
            if (!hasProgrammeArray(response))
                return new DayResult(false, Collections.emptyList(), status, "invalid_response");
            List<EpgProgrammeEntity> rows = parseResponse(response, feedId, channelId,
                    providerChannelId, fetchedAt, windowStart, windowEnd);
            return new DayResult(true, rows, status, rows.isEmpty() ? "empty_window" : "ok");
        } catch (Exception failure) {
            return new DayResult(false, Collections.emptyList(), -1,
                    failure.getClass().getSimpleName());
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readBounded(InputStream input) throws Exception {
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > MAX_RESPONSE_BYTES) throw new java.io.IOException("Migu EPG response too large");
                out.write(buffer, 0, count);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    static boolean hasProgrammeArray(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject body = root.optJSONObject("body");
            JSONArray programs = body == null ? null : body.optJSONArray("program");
            if (programs == null) return false;
            if (programs.length() == 0) return true;
            // Match parseResponse(): the provider may put the actual content
            // in a later block. Looking only at block 0 rejects valid CCTV/Migu
            // payloads before the multi-block parser ever gets a chance to run.
            for (int i = 0; i < programs.length(); i++) {
                JSONObject block = programs.optJSONObject(i);
                if (block != null && block.optJSONArray("content") != null) return true;
            }
            return false;
        } catch (org.json.JSONException malformed) {
            return false;
        }
    }

    private static long readTimestamp(Object value) {
        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();
            if (Double.isNaN(number) || Double.isInfinite(number) || number <= 0d) return 0L;
            long result = (long) number;
            return result < 100000000000L ? result * 1000L : result;
        }
        if (value instanceof String) {
            String text = ((String) value).trim();
            if (!text.matches("[0-9]{9,17}")) return 0L;
            try {
                long result = Long.parseLong(text);
                return result < 100000000000L ? result * 1000L : result;
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    static List<String> chinaDays(long startMillis, long endMillis) {
        if (endMillis <= startMillis) return Collections.emptyList();
        TimeZone china = TimeZone.getTimeZone("Asia/Shanghai");
        Calendar cursor = Calendar.getInstance(china, Locale.ROOT);
        cursor.setTimeInMillis(startMillis);
        cursor.set(Calendar.HOUR_OF_DAY, 0);
        cursor.set(Calendar.MINUTE, 0);
        cursor.set(Calendar.SECOND, 0);
        cursor.set(Calendar.MILLISECOND, 0);
        Calendar end = Calendar.getInstance(china, Locale.ROOT);
        end.setTimeInMillis(endMillis);
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        format.setTimeZone(china);
        ArrayList<String> result = new ArrayList<>();
        while (cursor.getTimeInMillis() <= endMillis && result.size() < MAX_DAYS_PER_LOOKUP) {
            result.add(format.format(cursor.getTime()));
            cursor.add(Calendar.DAY_OF_MONTH, 1);
        }
        return Collections.unmodifiableList(result);
    }

    private static String feedId(String channelId, String programId, String providerChannelId) {
        try {
            String value = channelId + "|" + programId + "|" + providerChannelId;
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 12; i++) hex.append(String.format(Locale.ROOT, "%02x", digest[i] & 0xff));
            return "migu-" + hex;
        } catch (Exception impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    static final class DayResult {
        final boolean success;
        final List<EpgProgrammeEntity> rows;
        final int httpStatus;
        final String diagnostic;
        DayResult(boolean success, List<EpgProgrammeEntity> rows) {
            this(success, rows, -1, success ? "ok" : "failed");
        }
        DayResult(boolean success, List<EpgProgrammeEntity> rows,
                int httpStatus, String diagnostic) {
            this.success = success;
            this.rows = rows == null ? Collections.emptyList() : rows;
            this.httpStatus = httpStatus;
            this.diagnostic = diagnostic == null ? "unknown" : diagnostic;
        }
    }

    private static boolean empty(String value) { return value == null || value.trim().isEmpty(); }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
