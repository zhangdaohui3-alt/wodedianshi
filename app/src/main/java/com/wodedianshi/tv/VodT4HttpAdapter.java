package com.wodedianshi.tv;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * Builds the script-free HTTP request variants used by TVBox type=4 providers.
 * This class deliberately performs no remote code loading or execution.
 */
public final class VodT4HttpAdapter {
    private VodT4HttpAdapter() {}

    public static String buildHomeUrl(String endpoint) {
        return append(endpoint, "filter", "true");
    }

    public static String buildSearchUrl(String endpoint, String keyword, int page) {
        String url = append(endpoint, "ac", "videolist");
        url = append(url, "wd", keyword == null ? "" : keyword.trim());
        return append(url, "pg", String.valueOf(Math.max(1, page)));
    }

    public static String buildCategoryUrl(String endpoint, String categoryId,
                                           String extension, int page) {
        String url = append(endpoint, "ac", "videolist");
        url = append(url, "t", categoryId == null ? "" : categoryId);
        if (extension != null && !extension.trim().isEmpty()) {
            String encoded = base64(extension.getBytes(StandardCharsets.UTF_8));
            url = append(url, "ext", encoded);
        }
        return append(url, "pg", String.valueOf(Math.max(1, page)));
    }

    public static String buildDetailUrl(String endpoint, String vodId) {
        String url = append(endpoint, "ac", "detail");
        return append(url, "ids", vodId == null ? "" : vodId);
    }

    public static String buildPlayUrl(String endpoint, String playFlag, String playId) {
        String url = append(endpoint, "play", playId == null ? "" : playId);
        if (playFlag != null && !playFlag.trim().isEmpty())
            url = append(url, "flag", playFlag);
        return url;
    }

    // Avoid java.util.Base64: it is unavailable on some Android 6/7 runtimes (minSdk 23).\n    private static String base64(byte[] input) {\n        final char[] alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();\n        StringBuilder out = new StringBuilder((input.length + 2) / 3 * 4);\n        for (int i = 0; i < input.length; i += 3) {\n            int a = input[i] & 0xff;\n            int b = i + 1 < input.length ? input[i + 1] & 0xff : 0;\n            int d = i + 2 < input.length ? input[i + 2] & 0xff : 0;\n            out.append(alphabet[a >>> 2]);\n            out.append(alphabet[((a & 3) << 4) | (b >>> 4)]);\n            out.append(i + 1 < input.length ? alphabet[((b & 15) << 2) | (d >>> 6)] : '=');\n            out.append(i + 2 < input.length ? alphabet[d & 63] : '=');\n        }\n        return out.toString();\n    }\n\n    private static String append(String endpoint, String key, String value) {
        String normalized = VodSourceDefinition.normalizeUrl(endpoint);
        int queryAt = normalized.indexOf('?');
        String base = queryAt < 0 ? normalized : normalized.substring(0, queryAt);
        String query = queryAt < 0 ? "" : normalized.substring(queryAt + 1);
        ArrayList<String> kept = new ArrayList<>();
        if (!query.isEmpty()) {
            for (String pair : query.split("&")) {
                String rawKey = pair;
                int equals = rawKey.indexOf('=');
                if (equals >= 0) rawKey = rawKey.substring(0, equals);
                try { rawKey = java.net.URLDecoder.decode(rawKey, "UTF-8"); }
                catch (Exception ignored) {}
                if (!key.equalsIgnoreCase(rawKey)) kept.add(pair);
            }
        }
        kept.add(encode(key) + "=" + encode(value == null ? "" : value));
        StringBuilder result = new StringBuilder(base).append('?');
        for (int i = 0; i < kept.size(); i++) {
            if (i > 0) result.append('&');
            result.append(kept.get(i));
        }
        return result.toString();
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException("UTF-8 unavailable", impossible);
        }
    }
}
