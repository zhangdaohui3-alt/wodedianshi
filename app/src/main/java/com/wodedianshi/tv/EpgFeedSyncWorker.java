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
import org.json.JSONException;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.net.HttpURLConnection;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;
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
    public static final String KEY_PROVIDER = "epg_provider";
    public static final String KEY_CNTV_CHANNEL_ID = "cntv_channel_id";
    public static final String KEY_CNTV_DATE = "cntv_date";
    private static final String PROVIDER_CNTV = "cntv";
    private static final String CNTV_ENDPOINT = "https://api.cntv.cn/epg/getEpgInfoByChannelNew";
    private static final int MAX_CNTV_RESPONSE_BYTES = 2 * 1024 * 1024;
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
        // CNTV and XMLTV share this worker but have different input contracts.
        // Dispatch CNTV before validating the XMLTV-only feed URL; otherwise
        // every correctly enqueued CNTV request fails immediately.
        String provider = getInputData().getString(KEY_PROVIDER);
        if (isCntvProvider(provider)) return doCntvWork();
        if (provider != null && !provider.trim().isEmpty()) return Result.failure();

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


    /**
     * Queue one CNTV channel/day into this same EPG worker and Room feed store.
     * The caller must pass an exact provider channel ID already represented by
     * a China-scoped TVG mapping; channel display names are never converted.
     */
    public static void enqueueCntvDay(Context context, String providerChannelId, String beijingDate) {
        if (context == null || !validProviderChannelId(providerChannelId) || !validBeijingDate(beijingDate))
            throw new IllegalArgumentException("A provider channel ID and valid Beijing date are required");
        String channel = providerChannelId.trim();
        String date = beijingDate.trim();
        String feedId = "cntv-" + channel + "-" + date;
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build();
        Data input = new Data.Builder().putString(KEY_PROVIDER, PROVIDER_CNTV)
                .putString(KEY_FEED_ID, feedId)
                .putString(KEY_CNTV_CHANNEL_ID, channel)
                .putString(KEY_CNTV_DATE, date).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(EpgFeedSyncWorker.class)
                .setConstraints(constraints).setInputData(input)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniqueWork(
                "mytv_china_epg_" + feedId, ExistingWorkPolicy.KEEP, request);
    }

    /** Enqueues the latest seven Beijing calendar days without changing device timezone. */
    public static void enqueueCntvSevenDayWindow(Context context, String providerChannelId, long nowMillis) {
        if (context == null || !validProviderChannelId(providerChannelId) || nowMillis <= 0L)
            throw new IllegalArgumentException("A provider channel ID and valid clock are required");
        for (String date : cntvSevenDayDates(nowMillis)) {
            enqueueCntvDay(context, providerChannelId, date);
        }
    }


    static boolean isCntvProvider(String provider) {
        return PROVIDER_CNTV.equals(provider);
    }

    static List<String> cntvSevenDayDates(long nowMillis) {
        if (nowMillis <= 0L) throw new IllegalArgumentException("A valid clock is required");
        Calendar day = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"), Locale.ROOT);
        day.setTimeInMillis(nowMillis);
        day.set(Calendar.HOUR_OF_DAY, 12);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        java.util.ArrayList<String> dates = new java.util.ArrayList<>(7);
        for (int offset = 0; offset < 7; offset++) {
            Calendar requested = (Calendar) day.clone();
            requested.add(Calendar.DAY_OF_MONTH, -offset);
            dates.add(format.format(requested.getTime()));
        }
        return java.util.Collections.unmodifiableList(dates);
    }

    static String buildCntvUrl(String providerChannelId, String beijingDate) {
        if (!validProviderChannelId(providerChannelId) || !validBeijingDate(beijingDate))
            throw new IllegalArgumentException("Invalid CNTV request identity");
        try {
            return CNTV_ENDPOINT + "?c=" + URLEncoder.encode(providerChannelId.trim(), "UTF-8")
                    + "&serviceId=tvcctv&d=" + beijingDate.trim();
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Result doCntvWork() {
        String feedId = getInputData().getString(KEY_FEED_ID);
        String channelId = getInputData().getString(KEY_CNTV_CHANNEL_ID);
        String date = getInputData().getString(KEY_CNTV_DATE);
        if (!validFeedId(feedId) || !validProviderChannelId(channelId) || !validBeijingDate(date))
            return Result.failure();
        if (isStopped() || SourceUpdateWorker.isSourceWorkActive()
                || SourceWorkPriorityPolicy.shouldYieldBackgroundWork()) return Result.retry();
        HttpURLConnection connection = null;
        try {
            URL requestUrl = new URL(buildCntvUrl(channelId, date));
            int redirects = 0;
            while (true) {
                connection = (HttpURLConnection) requestUrl.openConnection();
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Accept", "application/json, text/javascript");
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("User-Agent", "MyTV/4.0 EPG");
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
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
                if (status != HttpURLConnection.HTTP_OK
                        || !"https".equalsIgnoreCase(connection.getURL().getProtocol())) return Result.failure();
                break;
            }
            String contentType = connection.getContentType();
            if (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("text/html"))
                return Result.failure();
            if (connection.getContentLength() > MAX_CNTV_RESPONSE_BYTES) return Result.failure();
            String response;
            try (InputStream input = connection.getInputStream()) {
                response = readBoundedUtf8(input, MAX_CNTV_RESPONSE_BYTES);
            }
            if (isStopped() || SourceUpdateWorker.isSourceWorkActive()
                    || SourceWorkPriorityPolicy.shouldYieldBackgroundWork()) return Result.retry();
            List<XmlTvProgrammeParser.Programme> parsed = CntvEpgResponseParser.parse(response, channelId);
            RoomCatalogueReader.Snapshot catalogue = RoomCatalogueReader.read(getApplicationContext());
            RoomCatalogueEpgMapping.MappingBatch mapped =
                    RoomCatalogueEpgMapping.mapProgrammes(catalogue, parsed);
            if (mapped.matched.isEmpty()) return Result.failure();
            if (isStopped()) return Result.retry();
            int written = EpgProgrammeStore.publishCompleteFeed(
                    getApplicationContext(), feedId, mapped.matched, System.currentTimeMillis());
            return Result.success(new Data.Builder()
                    .putInt("parsed_programmes", parsed.size())
                    .putInt("mapped_programmes", written)
                    .putInt("unmapped_programmes", mapped.unmappedCount)
                    .putInt("ambiguous_programmes", mapped.ambiguousCount).build());
        } catch (ResponseTooLargeException oversized) {
            return Result.failure();
        } catch (IOException networkFailure) {
            return Result.retry();
        } catch (JSONException malformedJson) {
            return Result.failure();
        } catch (RuntimeException invalidFeed) {
            return Result.failure();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static final class ResponseTooLargeException extends IOException { }

    private static String readBoundedUtf8(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > maxBytes) throw new ResponseTooLargeException();
            output.write(buffer, 0, count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static boolean validProviderChannelId(String value) {
        return value != null && value.trim().matches("[A-Za-z0-9._-]{1,96}");
    }

    private static boolean validBeijingDate(String value) {
        if (value == null || !value.trim().matches("[0-9]{8}")) return false;
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        format.setLenient(false);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(value.trim(), position);
        return parsed != null && position.getIndex() == value.trim().length()
                && format.format(parsed).equals(value.trim());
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
