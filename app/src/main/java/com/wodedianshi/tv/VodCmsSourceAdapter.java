package com.wodedianshi.tv;

import java.net.URLEncoder;
import java.util.ArrayList;

/** Builds bounded, script-free MacCMS-compatible catalogue search requests. */
public final class VodCmsSourceAdapter {
    private VodCmsSourceAdapter() {}

    public static String buildSearchUrl(String endpoint, String keyword, int page) {
        if (endpoint == null || endpoint.trim().isEmpty()) {
            throw new IllegalArgumentException("empty CMS endpoint");
        }
        String value = VodSourceDefinition.normalizeUrl(endpoint);
        int fragment = value.indexOf('#');
        if (fragment >= 0) value = value.substring(0, fragment);
        int queryStart = value.indexOf('?');
        String base = queryStart < 0 ? value : value.substring(0, queryStart);
        String existing = queryStart < 0 ? "" : value.substring(queryStart + 1);
        ArrayList<String> retained = new ArrayList<>();
        if (!existing.isEmpty()) {
            for (String part : existing.split("&")) {
                String key = part;
                int equals = key.indexOf('=');
                if (equals >= 0) key = key.substring(0, equals);
                try { key = java.net.URLDecoder.decode(key, "UTF-8"); }
                catch (Exception ignored) {}
                if (!"ac".equalsIgnoreCase(key) && !"wd".equalsIgnoreCase(key)
                        && !"pg".equalsIgnoreCase(key)) retained.add(part);
            }
        }
        StringBuilder url = new StringBuilder(base);
        if (!retained.isEmpty()) {
            url.append('?');
            for (int i = 0; i < retained.size(); i++) {
                if (i > 0) url.append('&');
                url.append(retained.get(i));
            }
        }
        url.append(retained.isEmpty() ? '?' : '&')
                .append("ac=videolist&wd=")
                .append(encode(keyword == null ? "" : keyword.trim()))
                .append("&pg=").append(Math.max(1, page));
        return url.toString();
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException("UTF-8 is unavailable", impossible);
        }
    }
}
