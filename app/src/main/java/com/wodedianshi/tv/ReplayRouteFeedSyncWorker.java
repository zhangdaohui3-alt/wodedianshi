package com.wodedianshi.tv;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Downloads one explicitly configured, independently published replay-route feed.
 *
 * <p>This is the non-Migu route ingestion path. It accepts only HTTPS JSON feeds
 * containing complete time-parameterized archive URLs; it never promotes those
 * URLs into live backup sources. A malformed or empty response leaves the last
 * known-good Room snapshot untouched.</p>
 */
public final class ReplayRouteFeedSyncWorker extends Worker {
    public static final String KEY_FEED_ID = "replay_feed_id";
    public static final String KEY_FEED_URL = "replay_feed_url";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 3;

    public ReplayRouteFeedSyncWorker(@NonNull Context context,
            @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void enqueue(Context context, String feedId, String feedUrl) {
        validateConfiguration(context, feedId, feedUrl);
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build();
        Data input = new Data.Builder().putString(KEY_FEED_ID, feedId.trim())
                .putString(KEY_FEED_URL, feedUrl.trim()).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(
                ReplayRouteFeedSyncWorker.class)
                .setConstraints(constraints)
                .setInputData(input)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();
        // A newly saved feed URL must supersede an older queued/in-flight
        // request for the same feed ID; KEEP could silently fetch the stale URL.
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniqueWork(
                uniqueName(feedId), ExistingWorkPolicy.REPLACE, request);
    }

    public static void schedulePeriodic(Context context, String feedId, String feedUrl) {
        validateConfiguration(context, feedId, feedUrl);
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build();
        Data input = new Data.Builder().putString(KEY_FEED_ID, feedId.trim())
                .putString(KEY_FEED_URL, feedUrl.trim()).build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                ReplayRouteFeedSyncWorker.class, 12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(input)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniquePeriodicWork(
                uniqueName(feedId) + "_periodic", ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    public static void cancel(Context context, String feedId) {
        if (context == null || !isValidFeedId(feedId)) return;
        WorkManager manager = WorkManager.getInstance(context.getApplicationContext());
        manager.cancelUniqueWork(uniqueName(feedId));
        manager.cancelUniqueWork(uniqueName(feedId) + "_periodic");
    }

    @NonNull @Override public Result doWork() {
        String feedId = getInputData().getString(KEY_FEED_ID);
        String feedUrl = getInputData().getString(KEY_FEED_URL);
        if (!isValidFeedId(feedId) || !isValidFeedUrl(feedUrl)) return Result.failure();
        if (isStopped()) return Result.retry();

        try {
            FetchResult fetched = fetch(feedUrl);
            if (fetched.retryable) return Result.retry();
            if (fetched.payload.isEmpty()) return Result.failure();

            ReplayRouteFeedParser.Result parsed = ReplayRouteFeedParser.parse(
                    feedId, fetched.payload, System.currentTimeMillis());
            if (parsed.routes.isEmpty()) {
                android.util.Log.w("MyTVReplayFeed", "feed produced no validated routes"
                        + " feed=" + feedId + " rejected=" + parsed.rejectedRows);
                return Result.retry();
            }
            ReplayRouteFeedStore.ImportResult imported = ReplayRouteFeedStore.importFeed(
                    getApplicationContext(), feedId, fetched.payload, System.currentTimeMillis());
            if (imported.imported <= 0) return Result.retry();

            android.util.Log.i("MyTVReplayFeed", "feed snapshot committed"
                    + " feed=" + feedId + " imported=" + imported.imported
                    + " rejected=" + imported.rejected);
            return Result.success(new Data.Builder()
                    .putInt("imported_routes", imported.imported)
                    .putInt("rejected_routes", imported.rejected).build());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Result.retry();
        } catch (Exception failure) {
            android.util.Log.w("MyTVReplayFeed", "feed sync failed"
                    + " feed=" + feedId + " reason="
                    + failure.getClass().getSimpleName());
            return Result.retry();
        }
    }

    static boolean isValidFeedId(String value) {
        return value != null && value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}");
    }

    static boolean isValidFeedUrl(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = URI.create(value.trim());
            return uri.isAbsolute() && "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && !uri.getHost().trim().isEmpty()
                    && uri.getUserInfo() == null && uri.getFragment() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static boolean isRetryableStatus(int status) {
        return status == 408 || status == 425 || status == 429 || status >= 500;
    }

    private static void validateConfiguration(Context context, String feedId, String feedUrl) {
        if (context == null || !isValidFeedId(feedId) || !isValidFeedUrl(feedUrl))
            throw new IllegalArgumentException("A valid feed ID and HTTPS JSON URL are required");
    }

    private static String uniqueName(String feedId) {
        return "mytv_replay_route_feed_" + feedId.trim();
    }

    private static final class FetchResult {
        final String payload;
        final boolean retryable;
        FetchResult(String payload, boolean retryable) {
            this.payload = payload == null ? "" : payload;
            this.retryable = retryable;
        }
    }

    private FetchResult fetch(String feedUrl) throws Exception {
        URL current = new URL(feedUrl);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (isStopped()) throw new InterruptedException("worker stopped");
            if (!"https".equalsIgnoreCase(current.getProtocol()))
                return new FetchResult("", false);

            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) current.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "MyTV-ReplayFeed/1.0");
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty() || hop == MAX_REDIRECTS)
                        return new FetchResult("", false);
                    URL next = new URL(current, location.trim());
                    if (!"https".equalsIgnoreCase(next.getProtocol()))
                        return new FetchResult("", false);
                    current = next;
                    continue;
                }
                if (status < 200 || status >= 300)
                    return new FetchResult("", isRetryableStatus(status));

                try (InputStream input = connection.getInputStream()) {
                    return new FetchResult(readBounded(input), false);
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        return new FetchResult("", false);
    }

    private static String readBounded(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_RESPONSE_BYTES)
                throw new IllegalStateException("Replay feed response exceeds size limit");
            output.write(buffer, 0, count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
    }
}
