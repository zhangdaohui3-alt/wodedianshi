package com.wodedianshi.tv;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/**
 * Merges provider and playerContent request headers using HTTP's
 * case-insensitive field-name semantics. Values from the resolved play
 * response take precedence over source defaults without emitting duplicate
 * fields such as Referer and referer.
 */
public final class VodRequestHeaders {
    private static final Set<String> HOP_BY_HOP = new HashSet<>();
    static {
        Collections.addAll(HOP_BY_HOP,
                "connection", "keep-alive", "proxy-connection", "transfer-encoding",
                "te", "trailer", "upgrade", "http2-settings");
    }

    private VodRequestHeaders() { }

    /** Returns whether a header exists using HTTP case-insensitive name matching. */
    public static boolean containsHeader(Map<String, String> headers, String name) {
        if (headers == null || name == null || name.trim().isEmpty()) return false;
        for (String existing : headers.keySet()) {
            if (existing != null && existing.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    public static Map<String, String> merge(Map<String, String> defaults,
                                             Map<String, String> resolved) {
        LinkedHashMap<String, String> merged = new LinkedHashMap<>();
        putAllCaseInsensitive(merged, defaults);
        putAllCaseInsensitive(merged, resolved);
        return Collections.unmodifiableMap(merged);
    }

    /** Adds URL-scoped WebView cookies only when the provider did not supply Cookie. */
    public static Map<String, String> withCookieIfAbsent(Map<String, String> headers,
                                                          String cookie) {
        if (cookie == null || cookie.trim().isEmpty()
                || containsHeader(headers, "Cookie")) {
            return headers == null || headers.isEmpty()
                    ? Collections.<String, String>emptyMap() : headers;
        }
        LinkedHashMap<String, String> cookieHeader = new LinkedHashMap<>();
        cookieHeader.put("Cookie", cookie.trim());
        return merge(headers, cookieHeader);
    }

    /**
     * Removes HTTP hop-by-hop fields before handing an origin request to LibVLC.
     * These fields describe one transport connection, not the media resource,
     * and must never be treated as provider authentication requirements.
     * Also removes fields explicitly nominated by the Connection header.
     */
    public static Map<String, String> forLibVlc(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return Collections.emptyMap();
        Set<String> excluded = new HashSet<>(HOP_BY_HOP);
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry == null || entry.getKey() == null
                    || !"connection".equalsIgnoreCase(entry.getKey().trim())
                    || entry.getValue() == null) continue;
            for (String token : entry.getValue().split(",")) {
                String name = token.trim().toLowerCase(Locale.ROOT);
                if (!name.isEmpty()) excluded.add(name);
            }
        }
        LinkedHashMap<String, String> filtered = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            String name = entry.getKey().trim();
            if (!name.isEmpty() && !excluded.contains(name.toLowerCase(Locale.ROOT))) {
                filtered.put(name, entry.getValue());
            }
        }
        return Collections.unmodifiableMap(filtered);
    }

    private static void putAllCaseInsensitive(LinkedHashMap<String, String> target,
                                               Map<String, String> source) {
        if (source == null || source.isEmpty()) return;
        for (Map.Entry<String, String> entry : source.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            String name = entry.getKey().trim();
            if (name.isEmpty()) continue;
            String previous = null;
            for (String existing : target.keySet()) {
                if (existing.equalsIgnoreCase(name)) {
                    previous = existing;
                    break;
                }
            }
            if (previous != null) target.remove(previous);
            target.put(name, entry.getValue());
        }
    }
}
