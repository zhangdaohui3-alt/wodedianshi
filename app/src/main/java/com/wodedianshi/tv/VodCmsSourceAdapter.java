package com.wodedianshi.tv;

import java.net.URLEncoder;
import java.util.ArrayList;

/** Builds bounded, script-free MacCMS-compatible catalogue requests. */
public final class VodCmsSourceAdapter {
    private VodCmsSourceAdapter() {}

    public static String buildSearchUrl(String endpoint, String keyword, int page) {
        return buildUrl(endpoint, keyword, page, true);
    }

    /** Requests the provider's first catalogue pages without adding an empty wd search term. */
    public static String buildCatalogueUrl(String endpoint, int page) {
        return buildUrl(endpoint, "", page, false);
    }

    /** Fetches a single MacCMS detail record by its provider-owned ID. */
    public static String buildDetailUrl(String endpoint, String vodId) {
        if (vodId == null || vodId.trim().isEmpty())
            throw new IllegalArgumentException("empty CMS detail id");
        String value = buildCatalogueUrl(endpoint, 1);
        int query = value.indexOf('?');
        String base = query < 0 ? value : value.substring(0, query);
        String existing = query < 0 ? "" : value.substring(query + 1);
        ArrayList<String> retained = new ArrayList<>();
        for (String part : existing.split("&")) {
            String key = part;
            int equals = key.indexOf('=');
            if (equals >= 0) key = key.substring(0, equals);
            try { key = java.net.URLDecoder.decode(key, "UTF-8"); }
            catch (Exception ignored) {}
            if (!"ac".equalsIgnoreCase(key) && !"pg".equalsIgnoreCase(key)
                    && !"wd".equalsIgnoreCase(key) && !"t".equalsIgnoreCase(key))
                retained.add(part);
        }
        StringBuilder url = new StringBuilder(base).append('?');
        for (String part : retained) {
            if (url.charAt(url.length() - 1) != '?') url.append('&');
            url.append(part);
        }
        if (url.charAt(url.length() - 1) != '?') url.append('&');
        return url.append("ac=detail&ids=").append(encode(vodId.trim())).toString();
    }

    /** Requests one provider category; category IDs are source-specific, never guessed. */
    public static String buildCategoryUrl(String endpoint, String categoryId, int page) {
        if (categoryId == null || categoryId.trim().isEmpty())
            throw new IllegalArgumentException("empty CMS category id");
        String value = buildUrl(endpoint, "", page, false);
        return appendCategory(value, categoryId.trim());
    }

    private static String appendCategory(String url, String categoryId) {
        int query = url.indexOf('?');
        if (query < 0) return url + "?t=" + encode(categoryId);
        return url + "&t=" + encode(categoryId);
    }

    private static String buildUrl(String endpoint, String keyword, int page,
                                   boolean includeKeyword) {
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
                        && !"pg".equalsIgnoreCase(key) && !"t".equalsIgnoreCase(key))
                    retained.add(part);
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
        url.append(retained.isEmpty() ? '?' : '&').append("ac=videolist");
        if (includeKeyword) {
            url.append("&wd=").append(encode(keyword == null ? "" : keyword.trim()));
        }
        url.append("&pg=").append(Math.max(1, page));
        return url.toString();
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException("UTF-8 is unavailable", impossible);
        }
    }
}
