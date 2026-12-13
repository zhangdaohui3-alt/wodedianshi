package com.wodedianshi.tv;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * Builds script-free TVBox type=4 HTTP requests. Source ext is configuration
 * passed as "extend"; category filter selections are separately Base64 encoded
 * into "ext", matching the established type=4 request contract.
 */
public final class VodT4HttpAdapter {
    private VodT4HttpAdapter() {}

    public static String buildHomeUrl(String endpoint, String sourceExtension) {
        String url = append(endpoint, "filter", "true");
        return appendIfNotEmpty(url, "extend", sourceExtension);
    }

    public static String buildSearchUrl(String endpoint, String keyword, boolean quick,
                                         String sourceExtension) {
        String url = append(endpoint, "ac", "detail");
        url = append(url, "wd", keyword == null ? "" : keyword.trim());
        url = append(url, "quick", quick ? "true" : "false");
        return appendIfNotEmpty(url, "extend", sourceExtension);
    }

    public static String buildCategoryUrl(String endpoint, String categoryId,
                                           String filterJson, int page) {
        return buildCategoryUrl(endpoint, categoryId, filterJson, page, "");
    }

    /** Category requests carry both source-level extend and filter-selection ext. */
    public static String buildCategoryUrl(String endpoint, String categoryId,
                                           String filterJson, int page,
                                           String sourceExtension) {
        String url = append(endpoint, "ac", "detail");
        url = append(url, "filter", "true");
        url = append(url, "t", categoryId == null ? "" : categoryId);
        url = append(url, "pg", String.valueOf(Math.max(1, page)));
        if (filterJson != null && !filterJson.trim().isEmpty()) {
            String encoded = base64(filterJson.getBytes(StandardCharsets.UTF_8));
            url = append(url, "ext", encoded);
        }
        return appendIfNotEmpty(url, "extend", sourceExtension);
    }

    public static String buildDetailUrl(String endpoint, String vodId,
                                        String sourceExtension) {
        String url = append(endpoint, "ac", "detail");
        url = append(url, "ids", vodId == null ? "" : vodId);
        return appendIfNotEmpty(url, "extend", sourceExtension);
    }

    public static String buildPlayUrl(String endpoint, String playFlag, String playId,
                                      String sourceExtension) {
        String url = append(endpoint, "play", playId == null ? "" : playId);
        url = append(url, "flag", playFlag == null ? "" : playFlag);
        return appendIfNotEmpty(url, "extend", sourceExtension);
    }

    private static String appendIfNotEmpty(String url, String key, String value) {
        return value == null || value.trim().isEmpty() ? url : append(url, key, value);
    }

    // Android 6/7 compatible Base64 encoder; no java.util.Base64 dependency.
    private static String base64(byte[] input) {
        final char[] alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
        StringBuilder out = new StringBuilder((input.length + 2) / 3 * 4);
        for (int i = 0; i < input.length; i += 3) {
            int a = input[i] & 0xff;
            int b = i + 1 < input.length ? input[i + 1] & 0xff : 0;
            int d = i + 2 < input.length ? input[i + 2] & 0xff : 0;
            out.append(alphabet[a >>> 2]);
            out.append(alphabet[((a & 3) << 4) | (b >>> 4)]);
            out.append(i + 1 < input.length ? alphabet[((b & 15) << 2) | (d >>> 6)] : '=');
            out.append(i + 2 < input.length ? alphabet[d & 63] : '=');
        }
        return out.toString();
    }

    private static String append(String endpoint, String key, String value) {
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
