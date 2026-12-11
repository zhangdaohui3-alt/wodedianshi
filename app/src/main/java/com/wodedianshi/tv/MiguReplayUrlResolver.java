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
import java.util.concurrent.TimeUnit;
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
        // Bound the complete guest lookup plus CDN redirect resolution. Separate
        // socket timeouts alone can otherwise add up to more than 30 seconds.
        final long deadlineNanos = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(30L);
        HttpURLConnection connection = null;
        try {
            long timestamp = nowMillis;
            String salt = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1000000)) + "25";
            String signatureInput = md5(Long.toString(timestamp) + programId
                    + APP_VERSION.substring(0, 8));
            String sign = md5(signatureInput + SIGN_SUFFIX + salt.substring(0, 4));
            String clientId = md5(Long.toString(timestamp));
            String query = "sign=" + sign
                    + "&rateType=3&contId=" + programId
                    + "&timestamp=" + timestamp + "&salt=" + salt
                    + "&super4k=true&h265N=true";
            URL url = new URL(PLAY_URL + "?" + query);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            int requestBudget = remainingTimeoutMillis(deadlineNanos);
            if (requestBudget <= 0) return "";
            connection.setConnectTimeout(Math.min(CONNECT_TIMEOUT_MS, requestBudget));
            connection.setReadTimeout(Math.min(2000, requestBudget));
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
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                android.util.Log.w("MyTVReplay", "Migu URL refresh HTTP " + status
                        + " programId=" + programId);
                return "";
            }
            String payload;
            try (InputStream input = connection.getInputStream()) {
                payload = readBounded(input, deadlineNanos);
            }
            JSONObject root = new JSONObject(payload);
            JSONObject body = root.optJSONObject("body");
            JSONObject urlInfo = body == null ? null : body.optJSONObject("urlInfo");
            JSONObject content = body == null ? null : body.optJSONObject("content");
            String freshUrl = urlInfo == null ? "" : urlInfo.optString("url", "");
            String resolvedProgramId = content == null ? ""
                    : content.optString("contId", "");
            // Some guest playurl responses expose only body.urlInfo.url and omit
            // body.content.contId. The request itself was made with this exact
            // ProgramID; validate an echoed ID when present, but do not reject
            // a valid URL solely because the provider omitted the optional echo.
            if (freshUrl.isEmpty() || !matchesProgramId(programId, resolvedProgramId)) {
                String providerCode = safeProviderCode(root, body);
                android.util.Log.w("MyTVReplay", "Migu URL refresh returned no matching media route"
                        + " programId=" + programId
                        + " providerCode=" + (providerCode.isEmpty() ? "not_supplied" : providerCode)
                        + " urlPresent=" + !freshUrl.isEmpty()
                        + " programIdEchoMatches=" + matchesProgramId(programId, resolvedProgramId));
                return "";
            }
            // Migu may return an intermediate bofang redirect. Resolve the CDN
            // Location first; replay/signature parameters must be attached to the
            // final media URL, not to a short-lived redirect wrapper.
            freshUrl = resolveFinalPlaybackUrl(freshUrl, deadlineNanos);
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
            android.util.Log.w("MyTVReplay", "Migu fresh replay URL resolution failed"
                    + " programId=" + programId
                    + " reason=" + failure.getClass().getSimpleName());
            return "";
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String resolveFinalPlaybackUrl(String initialUrl, long deadlineNanos) {
        if (initialUrl == null || initialUrl.trim().isEmpty()) return "";
        String current = initialUrl.trim();
        try {
            // Replay URLs carry provider signatures and time-window parameters.
            // Never send them through a cleartext HTTP hop, even for the first probe.
            if (!"https".equalsIgnoreCase(new URL(current).getProtocol())) return "";
        } catch (Exception invalidInitialUrl) {
            return "";
        }
        boolean sawIntermediateRedirect = false;
        // Use the same deadline as the guest playurl request; redirect hops
        // consume only the time left in the overall resolution budget.
        for (int attempt = 0; attempt < 6; attempt++) {
            int remainingMillis = remainingTimeoutMillis(deadlineNanos);
            if (remainingMillis <= 0) return "";
            HttpURLConnection probe = null;
            try {
                probe = (HttpURLConnection) new URL(current).openConnection();
                probe.setRequestMethod("GET");
                probe.setConnectTimeout(Math.min(5000, remainingMillis));
                probe.setReadTimeout(Math.min(2000, remainingMillis));
                probe.setInstanceFollowRedirects(false);
                probe.setRequestProperty("User-Agent", "Mozilla/5.0");
                int status = probe.getResponseCode();
                String location = probe.getHeaderField("Location");
                if (location != null && !location.trim().isEmpty()) {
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
                    // A 200 HTML challenge/wait page is not a media URL. Read only
                    // a small prefix and require the HLS playlist signature before
                    // handing this endpoint to the player.
                    try (InputStream media = probe.getInputStream()) {
                        return isHlsPlaylistPrefix(readPrefix(media, deadlineNanos)) ? current : "";
                    }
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

    static void throwIfDeadlineExceeded(long deadlineNanos) throws java.net.SocketTimeoutException {
        if (deadlineNanos - System.nanoTime() <= 0L) {
            throw new java.net.SocketTimeoutException("Migu replay resolution deadline exceeded");
        }
    }

    static int remainingTimeoutMillis(long deadlineNanos) {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0L) return 0;
        long millis = TimeUnit.NANOSECONDS.toMillis(remainingNanos);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, millis));
    }

    static boolean isHlsPlaylistPrefix(byte[] prefix) {
        if (prefix == null || prefix.length == 0) return false;
        int offset = 0;
        if (prefix.length >= 3 && (prefix[0] & 0xff) == 0xef
                && (prefix[1] & 0xff) == 0xbb && (prefix[2] & 0xff) == 0xbf) {
            offset = 3;
        }
        while (offset < prefix.length && Character.isWhitespace((char) (prefix[offset] & 0xff))) {
            offset++;
        }
        byte[] signature = "#EXTM3U".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        if (prefix.length - offset < signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (prefix[offset + i] != signature[i]) return false;
        }
        return true;
    }

    private static byte[] readPrefix(InputStream input, long deadlineNanos) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int count;
        while (output.size() < 8192) {
            throwIfDeadlineExceeded(deadlineNanos);
            count = input.read(buffer, 0,
                    Math.min(buffer.length, 8192 - output.size()));
            if (count == -1) break;
            output.write(buffer, 0, count);
            if (count == 0) break;
        }
        return output.toByteArray();
    }

    static boolean isSuccessfulMediaStatus(int status) {
        return status >= 200 && status < 300;
    }

    static boolean shouldRetryEmptyRedirect(int status) {
        return status >= 300 && status < 400;
    }

    /** Extracts only a short provider status code; never logs response text or signed URLs. */
    static String safeProviderCode(JSONObject root, JSONObject body) {
        String[] values = {
                body == null ? "" : body.optString("playCode", ""),
                body == null ? "" : body.optString("code", ""),
                root == null ? "" : root.optString("playCode", ""),
                root == null ? "" : root.optString("code", "")
        };
        for (String value : values) {
            if (value != null) {
                String candidate = value.trim();
                if (candidate.matches("[A-Za-z0-9_-]{1,32}")) return candidate;
            }
        }
        return "";
    }

    static boolean matchesProgramId(String expected, String actual) {
        if (expected == null || expected.isEmpty()) return false;
        // The playurl API may omit body.content.contId on guest responses.
        // If it does echo an ID, it must match the requested channel exactly.
        return actual == null || actual.isEmpty() || expected.equals(actual);
    }

    static boolean isBofangWaitRedirect(String location) {
        if (location == null || location.trim().isEmpty()) return false;
        try {
            URL parsed = new URL(location.trim());
            if (!"https".equalsIgnoreCase(parsed.getProtocol())) return false;
            String host = parsed.getHost();
            if (host == null) return false;
            String normalized = host.toLowerCase(Locale.ROOT);
            // Match the bofang host label, not arbitrary names such as
            // bofang-attacker.example that merely share the same prefix.
            return normalized.equals("bofang") || normalized.startsWith("bofang.");
        } catch (Exception invalid) {
            return false;
        }
    }

    static String redirectTarget(String currentUrl, String location) {
        if (currentUrl == null || location == null || location.trim().isEmpty()) return "";
        String target = location.trim();
        if (isBofangWaitRedirect(target)) return "";
        try {
            URL base = new URL(currentUrl);
            URL resolved = new URL(base, target);
            String scheme = resolved.getProtocol();
            if (!"https".equalsIgnoreCase(scheme) || resolved.getHost() == null) return "";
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
            // Public Migu 720p clients index the key from the first digit of yyyyMMdd.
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

    private static String readBounded(InputStream input, long deadlineNanos) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count, total = 0;
        while (true) {
            throwIfDeadlineExceeded(deadlineNanos);
            count = input.read(buffer);
            if (count == -1) break;
            total += count;
            if (total > MAX_RESPONSE_BYTES) throw new java.io.IOException("Migu response too large");
            output.write(buffer, 0, count);
        }
        return output.toString("UTF-8");
    }
}
