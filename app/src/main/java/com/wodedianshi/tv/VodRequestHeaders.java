package com.wodedianshi.tv;

import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Validates per-title HTTP headers before they reach either playback engine. */
public final class VodRequestHeaders {
    private static final Pattern HEADER_NAME =
            Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}");
    private static final int MAX_HEADERS = 64;
    private static final int MAX_VALUE_LENGTH = 8192;
    private static final int MAX_TOTAL_LENGTH = 16384;

    private VodRequestHeaders() {}

    public static Map<String, String> sanitize(Map<String, String> source) {
        if (source == null || source.isEmpty()) return Collections.emptyMap();
        LinkedHashMap<String, String> safe = new LinkedHashMap<>();
        int total = 0;
        for (Map.Entry<String, String> entry : source.entrySet()) {
            if (safe.size() >= MAX_HEADERS) break;
            String name = entry.getKey();
            String value = entry.getValue();
            if (name == null || value == null || !HEADER_NAME.matcher(name).matches()) continue;
            if (value.length() > MAX_VALUE_LENGTH
                    || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) continue;
            int cost = name.length() + value.length();
            if (total + cost > MAX_TOTAL_LENGTH) continue;
            safe.put(name, value);
            total += cost;
        }
        return Collections.unmodifiableMap(safe);
    }

    public static Map<String, String> fromJson(JSONObject object) {
        if (object == null || object.length() == 0) return Collections.emptyMap();
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        java.util.Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = object.opt(key);
            if (value instanceof String) values.put(key, (String) value);
        }
        return sanitize(values);
    }

    public static JSONObject toJson(Map<String, String> source) {
        JSONObject result = new JSONObject();
        for (Map.Entry<String, String> entry : sanitize(source).entrySet()) {
            try { result.put(entry.getKey(), entry.getValue()); }
            catch (org.json.JSONException ignored) { }
        }
        return result;
    }

    public static String find(Map<String, String> headers, String name) {
        if (headers == null || name == null) return "";
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().toLowerCase(Locale.ROOT)
                    .equals(name.toLowerCase(Locale.ROOT))) {
                return entry.getValue() == null ? "" : entry.getValue();
            }
        }
        return "";
    }
}
