package com.wodedianshi.tv;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.wodedianshi.domain.epg.XmlTvProgrammeParser;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.RoomCatalogueEpgMapping;
import com.wodedianshi.tv.db.RoomCatalogueReader;

import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.net.URL;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Downloads one explicitly configured China EPG feed and publishes it only
 * after the complete XMLTV document parses and at least one channel ID maps.
 * Feed URLs are supplied by configuration; no unverified provider is baked in.
 */
public final class EpgFeedSyncWorker extends Worker {
    public static final String KEY_FEED_ID = "epg_feed_id";
    public static final String KEY_FEED_URL = "epg_feed_url";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 25000;
    private static final long MAX_DOCUMENT_BYTES = XmlTvProgrammeParser.MAX_DOCUMENT_BYTES;

    public EpgFeedSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /** Queue a configured feed once; WorkManager keeps duplicate feed requests singular. */
    public static void enqueue(Context context, String feedId, String feedUrl) {
        if (context == null || !validFeedId(feedId) || !validHttpsUrl(feedUrl))
            throw new IllegalArgumentException("A valid feed ID and HTTPS XMLTV URL are required");
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build();
        Data input = new Data.Builder().putString(KEY_FEED_ID, feedId.trim())
                .putString(KEY_FEED_URL, feedUrl.trim()).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(EpgFeedSyncWorker.class)
                .setConstraints(constraints)
                .setInputData(input)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniqueWork(
                "mytv_china_epg_" + feedId.trim(), ExistingWorkPolicy.KEEP, request);
    }

    /**
     * Keep the explicitly configured programme guide fresh even when the app
     * is not opened. WorkManager enforces the platform minimum interval and
     * runs only with network connectivity; foreground source discovery still
     * takes priority inside doWork().
     */
    public static void schedulePeriodic(Context context, String feedId, String feedUrl) {
        if (context == null || !validFeedId(feedId) || !validHttpsUrl(feedUrl))
            throw new IllegalArgumentException("A valid feed ID and HTTPS XMLTV URL are required");
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build();
        Data input = new Data.Builder().putString(KEY_FEED_ID, feedId.trim())
                .putString(KEY_FEED_URL, feedUrl.trim()).build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                EpgFeedSyncWorker.class, 12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(input)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniquePeriodicWork(
                "mytv_china_epg_periodic_" + feedId.trim(),
                ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    /** Cancel both an in-flight one-shot sync and the recurring job for a cleared feed. */
    public static void cancel(Context context, String feedId) {
        if (context == null || !validFeedId(feedId)) return;
        WorkManager manager = WorkManager.getInstance(context.getApplicationContext());
        manager.cancelUniqueWork("mytv_china_epg_" + feedId.trim());
        manager.cancelUniqueWork("mytv_china_epg_periodic_" + feedId.trim());
    }

    @NonNull @Override public Result doWork() {
        String feedId = getInputData().getString(KEY_FEED_ID);
        String feedUrl = getInputData().getString(KEY_FEED_URL);
        if (!validFeedId(feedId) || !validHttpsUrl(feedUrl)) return Result.failure();

        // EPG refresh is background work. Yield rather than compete with an
        // active source scan or a foreground-priority refresh.
        if (isStopped() || SourceUpdateWorker.isSourceWorkActive()
                || SourceWorkPriorityPolicy.shouldYieldBackgroundWork()) return Result.retry();

        HttpURLConnection connection = null;
        try {
            URL requestUrl = new URL(feedUrl);
            int redirects = 0;
            while (true) {
                connection = (HttpURLConnection) requestUrl.openConnection();
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                // Resolve redirects ourselves: never follow an HTTPS feed to HTTP,
                // credentials, or a non-standard port, and cap redirect chains.
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Accept", "application/xml, text/xml");
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("User-Agent", "MyTV/4.0 XMLTV");
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303
                        || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || redirects >= 3) return Result.failure();
                    URL redirected = new URL(requestUrl, location);
                    if (!validHttpsUrl(redirected.toString())) return Result.failure();
                    redirects++;
                    connection.disconnect();
                    connection = null;
                    requestUrl = redirected;
                    continue;
                }
                if (status == 408 || status == 429 || status >= 500) return Result.retry();
                if (status != HttpURLConnection.HTTP_OK) return Result.failure();
                if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) return Result.failure();
                break;
            }
            String contentType = connection.getContentType();
            if (contentType != null && contentType.toLowerCase(java.util.Locale.ROOT).contains("text/html"))
                return Result.failure();
            long declaredLength = connection.getContentLength();
            if (declaredLength > MAX_DOCUMENT_BYTES) return Result.failure();

            List<XmlTvProgrammeParser.Programme> parsed;
            InputStream raw = connection.getInputStream();
            try (InputStream input = decodeXmlTvStream(raw, connection.getURL().toString(),
                    contentType, connection.getContentEncoding())) {
                parsed = XmlTvProgrammeParser.parse(input, XmlTvProgrammeParser.MAX_PROGRAMMES);
            }
            if (isStopped() || SourceUpdateWorker.isSourceWorkActive()
                    || SourceWorkPriorityPolicy.shouldYieldBackgroundWork()) return Result.retry();

            RoomCatalogueReader.Snapshot catalogue = RoomCatalogueReader.read(getApplicationContext());
            RoomCatalogueEpgMapping.MappingBatch mapped =
                    RoomCatalogueEpgMapping.mapProgrammes(catalogue, parsed);
            // Never replace a known-good cache with an empty, unknown or
            // ambiguous feed. Provider ID corrections must be explicit first.
            if (mapped.matched.isEmpty()) return Result.failure();
            if (isStopped()) return Result.retry();
            EpgProgrammeStore.publishCompleteFeed(getApplicationContext(), feedId,
                    mapped.matched, System.currentTimeMillis());
            return Result.success(new Data.Builder()
                    .putInt("parsed_programmes", parsed.size())
                    .putInt("mapped_programmes", mapped.matched.size())
                    .putInt("unmapped_programmes", mapped.unmappedCount)
                    .putInt("ambiguous_programmes", mapped.ambiguousCount)
                    .build());
        } catch (IOException networkFailure) {
            return Result.retry();
        } catch (SAXException malformedXml) {
            return Result.failure();
        } catch (RuntimeException invalidFeed) {
            return Result.failure();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static InputStream decodeXmlTvStream(InputStream input, String feedUrl,
            String contentType, String contentEncoding) throws IOException {
        if (input == null) throw new IllegalArgumentException("input is required");
        boolean gzip = contentType != null
                && contentType.toLowerCase(Locale.ROOT).contains("gzip");
        gzip = gzip || (contentEncoding != null
                && contentEncoding.toLowerCase(Locale.ROOT).contains("gzip"));
        if (!gzip && feedUrl != null) {
            try {
                String path = new URL(feedUrl).getPath();
                gzip = path != null && (path.toLowerCase(Locale.ROOT).endsWith(".gz")
                        || path.toLowerCase(Locale.ROOT).endsWith(".gzip"));
            } catch (Exception ignored) { }
        }
        return gzip ? new GZIPInputStream(input) : input;
    }

    private static boolean validFeedId(String value) {
        return value != null && value.trim().matches("[A-Za-z0-9._-]{1,128}");
    }

    private static boolean validHttpsUrl(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URL url = new URL(value.trim());
            return "https".equalsIgnoreCase(url.getProtocol())
                    && url.getHost() != null && !url.getHost().isEmpty()
                    && url.getUserInfo() == null
                    && (url.getPort() == -1 || url.getPort() == 443);
        } catch (Exception invalid) {
            return false;
        }
    }
}
