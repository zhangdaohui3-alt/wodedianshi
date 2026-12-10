package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Collections;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONObject;

/**
 * Resolves a fresh guest Migu CDN URL for one historical programme.
 *
 * <p>Migu CDN URLs in imported M3U files are short-lived. A replay request must
 * resolve the ProgramID again before adding Beijing-time playback bounds; simply
 * appending catch-up parameters to an old CDN URL is not reliable. This adapter
 * uses the public guest 720p playurl flow and never supplies account credentials.</p>
 */
public final class MiguReplayUrlResolver {
    private static final String PLAY_URL =
            "https://play.miguvideo.com/playurl/v1/play/playurl";
    private static final String APP_VERSION = "2600034600";
    private static final String CHANNEL_ID = "2600034600-99000-201600010010028";
    private static final String SIGN_SUFFIX =
            "2cac4f2c6c3346a5b34e085725ef7e33migu";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int CONNECT_TIMEOUT_MS = 9000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;

    interface Transport {
        Response get(String url, Map<String, String> headers) throws Exception;
    }

    static final class Response {
        final int status;
        final String body;
        final String location;
        Response(int status, String body, String location) {
            this.status = status;
            this.body = body == null ? "" : body;
            this.location = location == null ? "" : location;
        }
    }

    private static final class HttpTransport implements Transport {
        @Override public Response get(String target, Map<String, String> headers) throws Exception {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(target).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                if (headers != null) for (Map.Entry<String, String> entry : headers.entrySet())
                    connection.setRequestProperty(entry.getKey(), entry.getValue());
                int status = connection.getResponseCode();
                String location = connection.getHeaderField("Location");
                String body = "";
                if (status >= 200 && status < 300) {
                    try (InputStream input = connection.getInputStream()) {
                        body = readBounded(input);
                    }
                }
                return new Response(status, body, location);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
    }

    private MiguReplayUrlResolver() {}

    /**
     * Returns a newly resolved replay endpoint, or an empty string on any
     * provider/network/format failure. Call only from a worker thread.
     */
    public static String resolveReplayEndpoint(String liveMiguUrl,
            ReplayRequestPolicy.Request request, long nowMillis) {
        String salt = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1000000)) + "25";
        return resolveReplayEndpoint(liveMiguUrl, request, nowMillis,
                new HttpTransport(), salt);
    }

    /** Deterministic transport seam for complete provider request/redirect tests. */
    static String resolveReplayEndpoint(String liveMiguUrl,
            ReplayRequestPolicy.Request request, long nowMillis,
            Transport transport, String salt) {
        if (request == null || !request.isReady() || nowMillis <= 0L
                || transport == null || salt == null || !salt.matches("[0-9]{8}")) return "";
        String programId = MiguReplayPolicy.programIdFromUrl(liveMiguUrl);
        if (programId.isEmpty()) return "";
        try {
            long timestamp = nowMillis;
            String signatureInput = md5(Long.toString(timestamp) + programId
                    + APP_VERSION.substring(0, 8));
            String sign = md5(signatureInput + SIGN_SUFFIX + salt.substring(0, 4));
            String clientId = md5(Long.toString(timestamp));
            String query = "sign=" + sign
                    + "&rateType=3&contId=" + programId
                    + "&timestamp=" + timestamp + "&salt=" + salt
                    + "&super4k=true&h265N=true";
            String target = PLAY_URL + "?" + query;
            HashMap<String, String> headers = new HashMap<>();
            headers.put("Accept", "application/json");
            headers.put("AppVersion", APP_VERSION);
            headers.put("TerminalId", "android");
            headers.put("X-UP-CLIENT-CHANNEL-ID", CHANNEL_ID);
            headers.put("ClientId", clientId);
            // CCTV5/5+ must not request the FLV appCode variant; Migu's own
            // public client documents that it can disable replay for these IDs.
            if (!"641886683".equals(programId) && !"641886773".equals(programId))
                headers.put("appCode", "miguvideo_default_android");
            Response response = transport.get(target, headers);
            if (response == null || response.status < 200 || response.status >= 300) {
                android.util.Log.w("MyTVReplay", "Migu URL refresh HTTP "
                        + (response == null ? -1 : response.status) + " programId=" + programId);
                return "";
            }
            JSONObject root = new JSONObject(response.body);
            JSONObject body = root.optJSONObject("body");
            JSONObject urlInfo = body == null ? null : body.optJSONObject("urlInfo");
            JSONObject content = body == null ? null : body.optJSONObject("content");
            String freshUrl = urlInfo == null ? "" : urlInfo.optString("url", "");
            String resolvedProgramId = content == null ? "" : content.optString("contId", "");
            if (freshUrl.isEmpty() || !matchesProgramId(programId, resolvedProgramId)) {
                android.util.Log.w("MyTVReplay", "Migu URL refresh returned no matching media route"
                        + " programId=" + programId);
                return "";
            }
            freshUrl = resolveFinalPlaybackUrl(freshUrl, transport);
            if (freshUrl.isEmpty()) {
                android.util.Log.w("MyTVReplay", "Migu CDN redirect did not yield a media URL"
                        + " programId=" + programId);
                return "";
            }
            String puData = queryValue(freshUrl, "puData");
            String ddCalcu = buildGuestDdCalcu(puData, programId, nowMillis);
            if (ddCalcu.isEmpty()) {
                android.util.Log.w("MyTVReplay", "Migu URL refresh missing puData"
                        + " programId=" + programId);
                return "";
            }
            String signedUrl = appendQuery(freshUrl, "ddCalcu", ddCalcu);
            signedUrl = appendQuery(signedUrl, "sv", "10004");
            signedUrl = appendQuery(signedUrl, "ct", "android");
            String replayUrl = appendReplayWindow(signedUrl,
                    request.requestStartMillis, request.requestEndMillis);
            if (replayUrl.isEmpty()) return "";
            android.util.Log.i("MyTVReplay", "Migu fresh replay URL resolved"
                    + " programId=" + programId
                    + " start=" + request.requestStartMillis
                    + " end=" + request.requestEndMillis);
            return replayUrl;
        } catch (Exception failure) {
            android.util.Log.w("MyTVReplay", "Migu URL refresh failed"
                    + " programId=" + programId
                    + " reason=" + failure.getClass().getSimpleName());
            return "";
        }
    }

    private static String resolveFinalPlaybackUrl(String initialUrl, Transport transport) {
        if (initialUrl == null || initialUrl.trim().isEmpty() || transport == null) return "";
        String current = initialUrl.trim();
        boolean sawIntermediateRedirect = false;
        for (int attempt = 0; attempt < 6; attempt++) {
            try {
                Response probe = transport.get(current,
                        Collections.singletonMap("User-Agent", "Mozilla/5.0"));
                if (probe == null) return "";
                String location = probe.location;
                if (location != null && !location.trim().isEmpty()) {
                    String next = redirectTarget(current, location);
                    if (next.isEmpty()) {
                        if (!isBofangWaitRedirect(location)) return "";
                        sawIntermediateRedirect = true;
                    } else {
                        sawIntermediateRedirect = true;
                        current = next;
                        continue;
                    }
                } else if (probe.status < 300 || probe.status >= 400) {
                    return probe.status >= 200 && probe.status < 300 ? current : "";
                } else if (shouldRetryEmptyRedirect(probe.status)) {
                    sawIntermediateRedirect = true;
                } else {
                    return "";
                }
            } catch (Exception transientFailure) {
                // Retry a bounded number of transient edge failures.
            }
            if (attempt < 5) {
                try { Thread.sleep(150L); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return "";
                }
            }
        }
        return sawIntermediateRedirect ? "" : current;
    }

    static boolean shouldRetryEmptyRedirect(int status) {
        return status >= 300 && status < 400;
    }

    static boolean matchesProgramId(String expected, String actual) {
        return expected != null && !expected.isEmpty()
                && actual != null && expected.equals(actual);
    }

    static boolean isBofangWaitRedirect(String location) {
        if (location == null) return false;
        String value = location.trim().toLowerCase(Locale.ROOT);
        return value.startsWith("http://bofang")
                || value.startsWith("https://bofang");
    }

    static String redirectTarget(String currentUrl, String location) {
        if (currentUrl == null || location == null || location.trim().isEmpty()) return "";
        String target = location.trim();
        if (isBofangWaitRedirect(target)) return "";
        try {
            URL base = new URL(currentUrl);
            URL resolved = new URL(base, target);
            String scheme = resolved.getProtocol();
            if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || resolved.getHost() == null) return "";
            return resolved.toExternalForm();
        } catch (Exception invalid) {
            return "";
        }
    }

    static String appendReplayWindow(String input, long startMillis, long endMillis) {
        if (input == null || input.trim().isEmpty() || startMillis <= 0L
                || endMillis <= startMillis) return "";
        String value = stripReplayBounds(input.trim());
        String start = beijingTime(startMillis);
        String end = beijingTime(endMillis);
        if (start.isEmpty() || end.isEmpty()) return "";
        return appendQuery(appendQuery(value, "playbackbegin", start),
                "playbackend", end);
    }

    static String buildGuestDdCalcu(String puData, String programId, long nowMillis) {
        if (puData == null || puData.isEmpty() || programId == null
                || !programId.matches("[0-9]{3,20}") || programId.length() <= 6
                || nowMillis <= 0L) return "";
        String keys = "cdabyzwxkl";
        String date = beijingDate(nowMillis);
        if (date.length() != 8) return "";
        StringBuilder result = new StringBuilder(puData.length() * 2 + 8);
        for (int i = 0; i < puData.length() / 2; i++) {
            result.append(puData.charAt(puData.length() - i - 1));
            result.append(puData.charAt(i));
            if (i == 1) result.append('v');
            else if (i == 2) result.append(keys.charAt(date.charAt(0) - '0'));
            else if (i == 3) result.append(keys.charAt(programId.charAt(6) - '0'));
            else if (i == 4) result.append('a');
        }
        return result.toString();
    }

    private static String queryValue(String input, String wanted) {
        int question = input.indexOf('?');
        if (question < 0) return "";
        int fragment = input.indexOf('#', question);
        String query = input.substring(question + 1,
                fragment < 0 ? input.length() : fragment);
        for (String pair : query.split("&")) {
            int equals = pair.indexOf('=');
            if (equals > 0 && wanted.equals(pair.substring(0, equals))) {
                return pair.substring(equals + 1);
            }
        }
        return "";
    }

    private static String stripReplayBounds(String input) {
        int fragmentAt = input.indexOf('#');
        String base = fragmentAt < 0 ? input : input.substring(0, fragmentAt);
        String fragment = fragmentAt < 0 ? "" : input.substring(fragmentAt);
        int queryAt = base.indexOf('?');
        if (queryAt < 0) return input;
        String path = base.substring(0, queryAt);
        StringBuilder kept = new StringBuilder();
        for (String pair : base.substring(queryAt + 1).split("&")) {
            String key = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
            if ("playbackbegin".equalsIgnoreCase(key)
                    || "playbackend".equalsIgnoreCase(key)) continue;
            if (kept.length() > 0) kept.append('&');
            kept.append(pair);
        }
        return path + (kept.length() == 0 ? "" : "?" + kept) + fragment;
    }

    private static String appendQuery(String input, String key, String value) {
        int fragmentAt = input.indexOf('#');
        String base = fragmentAt < 0 ? input : input.substring(0, fragmentAt);
        String fragment = fragmentAt < 0 ? "" : input.substring(fragmentAt);
        String separator = base.indexOf('?') >= 0 ? "&" : "?";
        return base + separator + key + "=" + value + fragment;
    }

    private static String beijingTime(long millis) {
        return format(millis, "yyyyMMddHHmmss");
    }

    private static String beijingDate(long millis) {
        return format(millis, "yyyyMMdd");
    }

    private static String format(long millis, String pattern) {
        SimpleDateFormat formatter = new SimpleDateFormat(pattern, Locale.ROOT);
        formatter.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return formatter.format(new Date(millis));
    }

    private static String md5(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("MD5")
                .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder(digest.length * 2);
        for (byte item : digest) result.append(String.format(Locale.ROOT, "%02x", item & 0xff));
        return result.toString();
    }

    private static String readBounded(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count, total = 0;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_RESPONSE_BYTES) throw new java.io.IOException("Migu response too large");
            output.write(buffer, 0, count);
        }
        return output.toString("UTF-8");
    }
}
