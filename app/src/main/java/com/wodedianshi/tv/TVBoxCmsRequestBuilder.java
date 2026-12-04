package com.wodedianshi.tv;

import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;

/** Builds conventional CMS list/search URLs without altering configured endpoint paths. */
public final class TVBoxCmsRequestBuilder {
    private TVBoxCmsRequestBuilder() {}

    public static String listUrl(String api, int page) {
        return build(api, "list", null, page);
    }

    public static String searchUrl(String api, String keyword, int page) {
        if (keyword == null || keyword.trim().isEmpty()) {
            throw new IllegalArgumentException("Search keyword is empty");
        }
        return build(api, "videolist", keyword.trim(), page);
    }

    private static String build(String api, String action, String keyword, int page) {
        if (!TVBoxSourcePolicy.isHttpEndpoint(api)) {
            throw new IllegalArgumentException("CMS API endpoint is invalid");
        }
        String endpoint = api.trim();
        int fragmentAt = endpoint.indexOf('#');
        String fragment = fragmentAt >= 0 ? endpoint.substring(fragmentAt) : "";
        String base = fragmentAt >= 0 ? endpoint.substring(0, fragmentAt) : endpoint;
        StringBuilder query = new StringBuilder(base);
        query.append(base.contains("?") ? (base.endsWith("?") || base.endsWith("&") ? "" : "&") : "?");
        appendUnlessPresent(query, base, "ac", action);
        if (keyword != null) appendUnlessPresent(query, base, "wd", encode(keyword));
        appendUnlessPresent(query, base, "pg", String.valueOf(Math.max(1, page)));
        return query.toString() + fragment;
    }

    private static void appendUnlessPresent(StringBuilder target, String original,
                                            String key, String value) {
        if (hasQueryKey(original, key)) return;
        if (target.length() > 0 && target.charAt(target.length() - 1) != '?'
                && target.charAt(target.length() - 1) != '&') target.append('&');
        target.append(key).append('=').append(value);
    }

    private static boolean hasQueryKey(String url, String key) {
        int queryAt = url.indexOf('?');
        if (queryAt < 0) return false;
        String query = url.substring(queryAt + 1);
        String[] parts = query.split("&");
        for (String part : parts) {
            int equals = part.indexOf('=');
            String candidate = equals < 0 ? part : part.substring(0, equals);
            if (key.equals(candidate)) return true;
        }
        return false;
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }
}
