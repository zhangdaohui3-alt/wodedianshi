package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    // Seven rolling days plus the EPG correction margins can touch ten China calendar dates.
    private static final int MAX_DAYS_PER_LOOKUP = 10;
    static final int MAX_CONCURRENT_DAYS = 5;
    static final long PER_DAY_TIMEOUT_SECONDS = 17L;
    static final long LOOKUP_TIMEOUT_MS = 40000L;

    /** Remaining wait for one date, capped by both its timeout and the provider deadline. */
    static long remainingDayWaitNanos(long deadlineNanos, long nowNanos) {
        long remaining = deadlineNanos - nowNanos;
        return Math.max(0L, Math.min(remaining,
                TimeUnit.SECONDS.toNanos(PER_DAY_TIMEOUT_SECONDS)));
    }

    /** Conservative upper bound for the bounded date-fetch waves. */
    static long worstCaseLookupMillis(int dayCount) {
        if (dayCount <= 0) return 0L;
        long waves = (dayCount + MAX_CONCURRENT_DAYS - 1L) / MAX_CONCURRENT_DAYS;
        return waves * PER_DAY_TIMEOUT_SECONDS * 1000L;
    }
    private static final long CACHE_MILLIS = 4L * 60L * 60L * 1000L;
    // A successful empty response is not durable evidence that a past day has
    // no programmes. Keep negative results briefly, then retry; real rows retain
    // the longer cache to avoid repeatedly querying the provider.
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
                || routes.isEmpty() || windowEndMillis <= windowStartMillis
                || nowMillis <= 0L) return 0;

        List<String> days = chinaDays(windowStartMillis, windowEndMillis);
        if (days.isEmpty()) return 0;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences("mytv", Context.MODE_PRIVATE);
        Set<String> visited = new HashSet<>();
        int published = 0;
        // Ten China calendar dates (seven rolling days plus EPG correction
        // margins) must finish within the UI's 40s lookup budget. Five bounded
        // workers process the dates in two waves.
        ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_DAYS);
        // One absolute budget covers every exact Migu ProgramID fallback route,
        // not a fresh 40 seconds per route. This keeps the whole catalogue refresh
        // bounded even when several provider IDs are unavailable in succession.
        final long lookupDeadlineNanos = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(LOOKUP_TIMEOUT_MS);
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

                String feedId = "migu-" + feedId(canonicalChannelId, programId, providerChannelId);
                String cachePrefix = "migu_replay_epg_" + feedId + "_";
                HashSet<String> keepCacheKeys = new HashSet<>();
                ArrayList<String> missingDays = new ArrayList<>();
                for (String day : days) {
                    // Split positive and negative cache entries. The old single
                    // timestamp also cached empty HTTP-200 responses for four hours;
                    // the new keys intentionally invalidate those legacy negatives.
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
                    // Cached rows for this ProgramID do not satisfy other
                    // exact Migu backup identities; keep walking the ranked pool.
                    continue;
                }

                // Fetch each distinct exact Migu ProgramID identity so replay
                // candidate resolution can retain independent backups. All dates
                // and routes share one absolute deadline to bound the total lookup.
                ArrayList<Future<DayResult>> pending = new ArrayList<>();
                for (String day : missingDays) {
                    final String requestedDay = day;
                    pending.add(pool.submit(() -> fetchDay(programId, requestedDay,
                            feedId, canonicalChannelId, providerChannelId,
                            windowStartMillis, windowEndMillis, nowMillis)));
                }

                ArrayList<EpgProgrammeEntity> rows = new ArrayList<>();
                ArrayList<String> completedDays = new ArrayList<>();
                ArrayList<String> completedEmptyDays = new ArrayList<>();
                for (int i = 0; i < pending.size(); i++) {
                    Future<DayResult> future = pending.get(i);
                    String requestedDay = missingDays.get(i);
                    try {
                        // Each date gets at most its own timeout, but all dates share
                        // one absolute provider deadline. A timed-out outer lookup must
                        // not turn into N sequential waits while the worker is closing.
                        long waitNanos = remainingDayWaitNanos(
                                lookupDeadlineNanos, System.nanoTime());
                        if (waitNanos <= 0L) {
                            future.cancel(true);
                            break;
                        }
                        DayResult result = future.get(waitNanos, TimeUnit.NANOSECONDS);
                        if (result.success) {
                            if (result.rows.isEmpty()) completedEmptyDays.add(requestedDay);
                            else completedDays.add(requestedDay);
                            rows.addAll(result.rows);
                        }
                        android.util.Log.i(TAG, "history day=" + requestedDay
                                + " programId=" + programId
                                + " http=" + result.httpStatus
                                + " result=" + result.diagnostic
                                + " rows=" + result.rows.size());
                    } catch (InterruptedException interrupted) {
                        for (Future<DayResult> outstanding : pending) outstanding.cancel(true);
                        Thread.currentThread().interrupt();
                        break;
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
                // Cache each successful day independently. A failed date is retried
                // next time instead of being hidden by a neighbouring HTTP 200.
                SharedPreferences.Editor editor = prefs.edit();
                for (String day : completedDays) {
                    editor.putLong(cachePrefix + day + "_data", nowMillis);
                    editor.remove(cachePrefix + day + "_empty");
                }
                for (String day : completedEmptyDays) {
                    editor.putLong(cachePrefix + day + "_empty", nowMillis);
                    editor.remove(cachePrefix + day + "_data");
                }
                editor.apply();
                android.util.Log.i(TAG, "channel=" + canonicalChannelId
                        + " programId=" + programId + " days=" + missingDays.size()
                        + " dataDays=" + completedDays.size()
                        + " emptyDays=" + completedEmptyDays.size()
                        + " rows=" + rows.size() + " published=" + published);
                // If this provider ID is completely unavailable, or its EPG
                // contains no programme rows in the requested window, try the next
                // ranked exact Migu backup route. Once real rows are present, keep
                // this provider identity and retry only missing dates later.
                // Do not stop after the first successful ProgramID: another
                // exact backup identity may be the only route matching a programme.
            }
        } finally {
            pool.shutdownNow();
        }
        return published;
    }

    /**
     * Drops cached Migu guide rows for ProgramIDs removed by a successfully
     * refreshed catalogue. Keep every still-current backup ProgramID so a
     * secondary Migu route remains eligible if the preferred one is unavailable.
     */
    static int pruneObsoleteCachedFeeds(Context context, String canonicalChannelId,
            List<ReplayProgrammeCatalog.SourceRoute> routes) {
        if (context == null || empty(canonicalChannelId) || routes == null
                || routes.isEmpty()) return 0;
        HashSet<String> activeFeedIds = new HashSet<>();
        for (ReplayProgrammeCatalog.SourceRoute route : routes) {
            if (route == null || route.scopes == null || !route.scopes.contains("china")
                    || route.replay == null
                    || !MiguReplayPolicy.isMiguReplayRoute(route.url, route.replay)) continue;
            String programId = MiguReplayPolicy.programIdFromUrl(route.url);
            String providerChannelId = clean(route.replay.tvgId);
            if (empty(programId) || empty(providerChannelId)) continue;
            activeFeedIds.add("migu-" + feedId(canonicalChannelId,
                    programId, providerChannelId));
        }
        if (activeFeedIds.isEmpty()) return 0;
        return EpgProgrammeStore.pruneObsoleteMiguFeeds(context, canonicalChannelId,
                new ArrayList<>(activeFeedIds));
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
            // Do not assume the provider returns exactly one group in "program".
            // An empty first group must not hide valid content in later groups.
            for (int groupIndex = 0; groupIndex < programs.length(); groupIndex++) {
                JSONObject group = programs.optJSONObject(groupIndex);
                JSONArray items = group == null ? null : group.optJSONArray("content");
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

    /** Backward-compatible facade; shared CNTV logic lives outside either provider. */
    static String cntvChannelCode(String name, String tvgName) {
        return CntvEpgPolicy.channelCode(name, tvgName);
    }

    static List<EpgProgrammeEntity> parseCntvResponse(String json, String code,
            String feedId, String channelId, String providerChannelId, long fetchedAt,
            long windowStartMillis, long windowEndMillis) {
        return CntvEpgPolicy.parseResponse(json, code, feedId, channelId,
                providerChannelId, fetchedAt, windowStartMillis, windowEndMillis);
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

    private static boolean hasProgrammeArray(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject body = root.optJSONObject("body");
            JSONArray programs = body == null ? null : body.optJSONArray("program");
            if (programs == null) return false;
            if (programs.length() == 0) return true;
            for (int i = 0; i < programs.length(); i++) {
                JSONObject group = programs.optJSONObject(i);
                if (group != null && group.optJSONArray("content") != null) return true;
            }
            return programs.length() == 0;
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
        return CntvEpgPolicy.chinaDays(startMillis, endMillis);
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

    private static final class DayResult {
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
