package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;
import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * Independent CNTV programme feed for the Yangshipin replay route.
 *
 * <p>It deliberately does not require a Migu ProgramID or a Migu live URL.
 * Rows retain the channel's exact TVG identity so the normal replay candidate
 * policy can join them without fuzzy channel-name matching.</p>
 */
public final class YangshipinReplayEpgProvider {
    private static final String TAG = "MyTVYangshipinEPG";
    private static final String API =
            "https://api.cntv.cn/epg/epginfo3?serviceId=shiyi&d=";
    private static final int CONNECT_TIMEOUT_MS = 2500;
    private static final int READ_TIMEOUT_MS = 3500;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_CONCURRENT_DAYS = 5;
    private static final long DAY_TIMEOUT_SECONDS = 9L;
    private static final long LOOKUP_TIMEOUT_MS = 40000L;
    private static final long DATA_CACHE_MILLIS = 4L * 60L * 60L * 1000L;
    private static final long EMPTY_CACHE_MILLIS = 15L * 60L * 1000L;

    private YangshipinReplayEpgProvider() {}

    /** One absolute deadline caps all date waits in this provider refresh. */
    static long remainingDayWaitNanos(long deadlineNanos, long nowNanos) {
        long remaining = deadlineNanos - nowNanos;
        return Math.max(0L, Math.min(remaining,
                TimeUnit.SECONDS.toNanos(DAY_TIMEOUT_SECONDS)));
    }

    /** Fetches missing CNTV programme dates without depending on Migu source routes. */
    public static int refreshWindow(Context context, String canonicalChannelId,
            long windowStartMillis, long windowEndMillis, long nowMillis) {
        if (context == null || empty(canonicalChannelId) || nowMillis <= 0L
                || windowEndMillis <= windowStartMillis) return 0;
        Context app = context.getApplicationContext();
        ChannelEntity channel = RoomDatabaseProvider.get(app).channelDao()
                .getChannelById(canonicalChannelId);
        if (channel == null || empty(channel.tvgId)
                || YangshipinReplayChannelPolicy.forChannelLabel(
                        channel.name, channel.tvgName) == null) return 0;

        String code = CntvEpgPolicy.channelCode(channel.name, channel.tvgName);
        if (empty(code)) return 0;
        List<String> days = CntvEpgPolicy.chinaDays(
                windowStartMillis, windowEndMillis);
        if (days.isEmpty()) return 0;

        String providerChannelId = channel.tvgId.trim();
        String feedId = feedId(canonicalChannelId, providerChannelId);
        String prefix = "yangshipin_cntv_epg_" + feedId + "_";
        SharedPreferences prefs = app.getSharedPreferences("mytv", Context.MODE_PRIVATE);
        ArrayList<String> missing = new ArrayList<>();
        for (String day : days) {
            long dataAt = prefs.getLong(prefix + day + "_data", 0L);
            long emptyAt = prefs.getLong(prefix + day + "_empty", 0L);
            boolean dataFresh = dataAt > 0L && nowMillis >= dataAt
                    && nowMillis - dataAt < DATA_CACHE_MILLIS;
            boolean emptyFresh = emptyAt > 0L && nowMillis >= emptyAt
                    && nowMillis - emptyAt < EMPTY_CACHE_MILLIS;
            if (!dataFresh && !emptyFresh) missing.add(day);
        }
        if (missing.isEmpty()) return 0;

        ExecutorService pool = Executors.newFixedThreadPool(
                Math.min(MAX_CONCURRENT_DAYS, missing.size()));
        int published = 0;
        try {
            final long lookupDeadlineNanos = System.nanoTime()
                    + TimeUnit.MILLISECONDS.toNanos(LOOKUP_TIMEOUT_MS);
            ArrayList<Future<DayResult>> pending = new ArrayList<>();
            for (String day : missing) {
                pending.add(pool.submit(() -> fetchDay(code, day, feedId,
                        canonicalChannelId, providerChannelId, nowMillis,
                        windowStartMillis, windowEndMillis)));
            }
            SharedPreferences.Editor cache = prefs.edit();
            ArrayList<EpgProgrammeEntity> rows = new ArrayList<>();
            for (int i = 0; i < pending.size(); i++) {
                String day = missing.get(i);
                try {
                    long waitNanos = remainingDayWaitNanos(
                            lookupDeadlineNanos, System.nanoTime());
                    if (waitNanos <= 0L) {
                        for (Future<DayResult> outstanding : pending) outstanding.cancel(true);
                        break;
                    }
                    DayResult result = pending.get(i).get(waitNanos, TimeUnit.NANOSECONDS);
                    if (!result.success) continue;
                    if (result.rows.isEmpty()) {
                        cache.putLong(prefix + day + "_empty", nowMillis);
                        cache.remove(prefix + day + "_data");
                    } else {
                        rows.addAll(result.rows);
                        cache.putLong(prefix + day + "_data", nowMillis);
                        cache.remove(prefix + day + "_empty");
                    }
                    android.util.Log.i(TAG, "day=" + day + " code=" + code
                            + " http=" + result.httpStatus + " rows=" + result.rows.size());
                } catch (Exception failure) {
                    pending.get(i).cancel(true);
                    android.util.Log.w(TAG, "day=" + day + " code=" + code
                            + " result=" + failure.getClass().getSimpleName());
                    if (failure instanceof InterruptedException) {
                        for (Future<DayResult> outstanding : pending) outstanding.cancel(true);
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            // Publish Room rows before marking successful dates fresh. If the
            // database write fails, leave the cache untouched so the next lookup retries.
            if (!rows.isEmpty()) {
                published = EpgProgrammeStore.upsertProviderProgrammes(app, rows);
            }
            cache.apply();
        } finally {
            pool.shutdownNow();
        }
        android.util.Log.i(TAG, "channel=" + canonicalChannelId + " code=" + code
                + " days=" + missing.size() + " published=" + published);
        return published;
    }

    private static DayResult fetchDay(String code, String day, String feedId,
            String channelId, String providerChannelId, long fetchedAt,
            long windowStart, long windowEnd) {
        HttpURLConnection connection = null;
        try {
            String encodedCode = java.net.URLEncoder.encode(code, "UTF-8");
            connection = (HttpURLConnection) new URL(API + day + "&c=" + encodedCode)
                    .openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "MyTV/4.30 independent replay EPG");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK)
                return new DayResult(false, Collections.emptyList(), status);
            String json;
            try (InputStream input = connection.getInputStream()) {
                json = readBounded(input);
            }
            JSONObject root = new JSONObject(json);
            JSONObject body = root.optJSONObject(code);
            if (body == null || body.optJSONArray("program") == null)
                return new DayResult(false, Collections.emptyList(), status);
            List<EpgProgrammeEntity> rows = CntvEpgPolicy.parseResponse(
                    json, code, feedId, channelId, providerChannelId, fetchedAt,
                    windowStart, windowEnd);
            return new DayResult(true, rows, status);
        } catch (Exception failure) {
            return new DayResult(false, Collections.emptyList(), -1);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readBounded(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count, total = 0;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_RESPONSE_BYTES)
                throw new java.io.IOException("CNTV EPG response too large");
            output.write(buffer, 0, count);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    private static String feedId(String channelId, String providerChannelId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (channelId + "|" + providerChannelId).getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder("yangshipin-cntv-");
            for (int i = 0; i < 12; i++)
                value.append(String.format(Locale.ROOT, "%02x", digest[i] & 0xff));
            return value.toString();
        } catch (Exception impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static final class DayResult {
        final boolean success;
        final List<EpgProgrammeEntity> rows;
        final int httpStatus;
        DayResult(boolean success, List<EpgProgrammeEntity> rows, int httpStatus) {
            this.success = success;
            this.rows = rows == null ? Collections.emptyList() : rows;
            this.httpStatus = httpStatus;
        }
    }
}
