package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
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

    private MiguReplayUrlResolver() {}

    /**
     * Returns a newly resolved replay endpoint, or an empty string on any
     * provider/network/format failure. Call only from a worker thread.
     */
    public static String resolveReplayEndpoint(String liveMiguUrl,
            ReplayRequestPolicy.Request request, long nowMillis) {
        if (request == null || !request.isReady() || nowMillis <= 0L) return "";
        String programId = MiguReplayPolicy.programIdFromUrl(liveMiguUrl);
        if (programId.isEmpty()) return "";
        HttpURLConnection connection = null;
        String stage = "playurl_request";
        try {
            long timestamp = nowMillis;
            String salt = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1000000)) + "25";
            String signatureInput = md5(Long.toString(timestamp) + programId
                    + APP_VERSION.substring(0, 8));
            String sign = md5(signatureInput + SIGN_SUFFIX + salt.substring(0, 4));
            String clientId = md5(Long.toString(timestamp));
            // Keep the proven anonymous Android HLS request shape. In
            // particular, do not set flvEnable=true: public Migu clients report
            // that flag can switch the response away from the expected M3U8 URL.
            String query = "sign=" + sign
                    + "&rateType=3&contId=" + programId
                    + "&timestamp=" + timestamp + "&salt=" + salt
                    + "&super4k=true&h265N=true";
            URL url = new URL(PLAY_URL + "?" + query);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("AppVersion", APP_VERSION);
            connection.setRequestProperty("TerminalId", "android");
            connection.setRequestProperty("X-UP-CLIENT-CHANNEL-ID", CHANNEL_ID);
            connection.setRequestProperty("ClientId", clientId);
            // CCTV5/5+ must not request the FLV appCode variant; Migu's own
            // public client documents that it can disable replay for these IDs.
            if (!"641886683".equals(programId) && !"641886773".equals(programId)) {
                connection.setRequestProperty("appCode", "miguvideo_default_android");
            }
            stage = "playurl_http_response";
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                android.util.Log.w("MyTVReplay", "Migu URL refresh HTTP " + status
                        + " programId=" + programId);
                return "";
            }
            stage = "playurl_response_body";
            String payload;
            try (InputStream input = connection.getInputStream()) {
                payload = readBounded(input);
            }
            stage = "playurl_json_parse";
            JSONObject root = new JSONObject(payload);
            JSONObject body = root.optJSONObject("body");
            JSONObject content = body == null ? null : body.optJSONObject("content");
            String freshUrl = body == null ? "" : selectMediaUrl(body, "3");
            String resolvedProgramId = content == null ? ""
                    : content.optString("contId", "");
            if (resolvedProgramId.isEmpty()) {
                resolvedProgramId = queryValue(freshUrl, "ProgramID");
            }
            if (freshUrl.isEmpty() || !matchesProgramId(programId, resolvedProgramId)) {
                android.util.Log.w("MyTVReplay", "Migu URL refresh returned no matching media route"
                        + " programId=" + programId
                        + " rootKeys=" + jsonKeys(root)
                        + " providerCode=" + safeDiagnosticValue(root, "code")
                        + " playCode=" + safeDiagnosticValue(root, "playCode")
                        + " httpMessage=" + safeDiagnosticValue(root, "httpmessage")
                        + " providerMessage=" + safeDiagnosticValue(root, "message")
                        + " bodyKeys=" + jsonKeys(body)
                        + " bodyFieldTypes=" + jsonFieldTypes(body)
                        + " urlInfosType=" + jsonType(body, "urlInfos")
                        + " mediaFilesType=" + jsonType(body, "mediaFiles")
                        + " urlInfoType=" + jsonType(body, "urlInfo")
                        + " urlInfoKeys=" + jsonObjectKeys(body, "urlInfo")
                        + " urlInfosAIType=" + jsonType(body, "urlInfosAI")
                        + " urlInfosAIKeys=" + jsonObjectKeys(body, "urlInfosAI")
                        + " contentType=" + jsonType(body, "content")
                        + " contentKeys=" + jsonObjectKeys(body, "content")
                        + " urlInfosCount=" + jsonArrayLength(body, "urlInfos")
                        + " mediaFilesCount=" + jsonArrayLength(body, "mediaFiles")
                        + " selectedUrl=" + !freshUrl.isEmpty()
                        + " resolvedProgramIdPresent=" + !resolvedProgramId.isEmpty()
                        + " programIdMatches=" + matchesProgramId(programId, resolvedProgramId));
                return "";
            }
            // Migu may return an intermediate bofang redirect. Resolve the CDN
            // Location first; replay/signature parameters must be attached to the
            // final media URL, not to a short-lived redirect wrapper.
            stage = "cdn_redirect_resolution";
            freshUrl = resolveFinalPlaybackUrl(freshUrl);
            if (freshUrl.isEmpty()) {
                android.util.Log.w("MyTVReplay", "Migu CDN redirect did not yield a media URL"
                        + " programId=" + programId);
                return "";
            }
            stage = "guest_signature";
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
            android.util.Log.w("MyTVReplay", "Migu fresh replay URL resolution failed"
                    + " programId=" + programId
                    + " stage=" + stage
                    + " reason=" + failure.getClass().getSimpleName());
            return "";
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String resolveFinalPlaybackUrl(String initialUrl) {
        if (initialUrl == null || initialUrl.trim().isEmpty()) return "";
        String current = initialUrl.trim();
        boolean sawIntermediateRedirect = false;
        for (int attempt = 0; attempt < 6; attempt++) {
            HttpURLConnection probe = null;
            try {
                probe = (HttpURLConnection) new URL(current).openConnection();
                probe.setRequestMethod("GET");
                probe.setConnectTimeout(5000);
                probe.setReadTimeout(5000);
                probe.setInstanceFollowRedirects(false);
                probe.setRequestProperty("User-Agent", "Mozilla/5.0");
                int status = probe.getResponseCode();
                String location = probe.getHeaderField("Location");
                if (status >= 300 && status < 400
                        && location != null && !location.trim().isEmpty()) {
                    String next = redirectTarget(current, location);
                    if (next.isEmpty()) {
                        // Migu's transient "bofang" location is a waiting response,
                        // not a media URL. Keep the same resolver URL and retry it
                        // after the bounded 150 ms delay below, matching the public
                        // client. Reject every other unsafe redirect immediately.
                        if (!isBofangWaitRedirect(location)) return "";
                        sawIntermediateRedirect = true;
                    } else {
                        // Migu may chain a CDN edge through more than one redirect.
                        // Follow each hop before reading puData from the final media
                        // URL; never sign a short-lived redirect wrapper.
                        sawIntermediateRedirect = true;
                        current = next;
                        continue;
                    }
                } else if (isSuccessfulMediaStatus(status)) {
                    // A direct media response is acceptable only for successful
                    // HTTP statuses. 4xx/5xx must never be signed as a playable URL.
                    return current;
                } else if (shouldRetryEmptyRedirect(status)) {
                    // Some Migu edges briefly return an empty Location header.
                    // Retry the same resolver URL, with the bounded delay below.
                    sawIntermediateRedirect = true;
                } else {
                    return "";
                }
            } catch (Exception transientFailure) {
                // The provider's edge may briefly return an empty/invalid redirect.
            } finally {
                if (probe != null) probe.disconnect();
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

    static String selectMediaUrl(JSONObject body, String requestedRateType) {
        if (body == null) return "";
        JSONArray urls = body.optJSONArray("urlInfos");
        JSONArray media = body.optJSONArray("mediaFiles");
        if (urls == null) {
            JSONObject single = body.optJSONObject("urlInfo");
            return single == null ? "" : single.optString("url", "");
        }
        int fallback = -1;
        for (int i = 0; i < urls.length(); i++) {
            JSONObject item = urls.optJSONObject(i);
            if (item == null) continue;
            String candidate = item.optString("url", "");
            if (candidate.isEmpty()) continue;
            if (fallback < 0) fallback = i;
            JSONObject mediaItem = media == null ? null : media.optJSONObject(i);
            String rateType = mediaItem == null ? item.optString("rateType", "")
                    : mediaItem.optString("rateType", item.optString("rateType", ""));
            if (!requestedRateType.isEmpty() && requestedRateType.equals(rateType)) {
                return candidate;
            }
        }
        // Some provider responses omit rate metadata; only then use the first
        // non-empty URL. If metadata exists but the requested quality is absent,
        // do not silently downgrade to an unrelated rendition.
        if (media == null || media.length() == 0) {
            JSONObject item = fallback < 0 ? null : urls.optJSONObject(fallback);
            return item == null ? "" : item.optString("url", "");
        }
        return "";
    }

    private static String safeDiagnosticValue(JSONObject object, String key) {
        if (object == null || !object.has(key) || object.isNull(key)) return "null";
        Object value = object.opt(key);
        if (value instanceof JSONObject || value instanceof JSONArray) {
            return value.getClass().getSimpleName();
        }
        String text = String.valueOf(value).replaceAll("[\\r\\n\\t]", " ");
        return text.length() > 80 ? text.substring(0, 80) : text;
    }

    private static String jsonFieldTypes(JSONObject object) {
        if (object == null) return "[]";
        java.util.ArrayList<String> fields = new java.util.ArrayList<>();
        java.util.Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) {
            String key = iterator.next();
            fields.add(key + ":" + jsonType(object, key));
        }
        java.util.Collections.sort(fields);
        return fields.toString();
    }

    private static String jsonType(JSONObject object, String key) {
        if (object == null || !object.has(key)) return "missing";
        if (object.isNull(key)) return "null";
        Object value = object.opt(key);
        if (value instanceof JSONArray) return "array";
        if (value instanceof JSONObject) return "object";
        return value == null ? "null" : value.getClass().getSimpleName();
    }

    private static int jsonArrayLength(JSONObject object, String key) {
        JSONArray value = object == null ? null : object.optJSONArray(key);
        return value == null ? -1 : value.length();
    }

    private static String jsonObjectKeys(JSONObject parent, String key) {
        return jsonKeys(parent == null ? null : parent.optJSONObject(key));
    }

    private static String jsonKeys(JSONObject object) {
        if (object == null) return "[]";
        java.util.ArrayList<String> keys = new java.util.ArrayList<>();
        java.util.Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) keys.add(iterator.next());
        java.util.Collections.sort(keys);
        return keys.toString();
    }

    static boolean isSuccessfulMediaStatus(int status) {
        return status >= 200 && status < 300;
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
            else if (i == 2) result.append(keys.charAt(date.charAt(2) - '0'));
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
