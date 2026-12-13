package com.wodedianshi.tv;

import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Safe parser for TVBox type=4 episode IDs and HTTP play responses.
 * Opaque play IDs are retained as data and are only sent back to the same
 * configured HTTP endpoint at click time; no Spider/JAR/JS code is executed.
 */
public final class VodT4PlaybackParser {
    private static final int MAX_LINES = 32;
    private static final int MAX_EPISODES_PER_LINE = 500;
    private static final int MAX_ID_LENGTH = 4096;

    public static final class Episode {
        public final String lineName;
        public final String name;
        public final String playId;

        Episode(String lineName, String name, String playId) {
            this.lineName = lineName;
            this.name = name;
            this.playId = playId;
        }

        public boolean isDirect() {
            return isSafeHttpUrl(playId);
        }
    }

    private VodT4PlaybackParser() {}

    /** Parse MacCMS line/episode separators without assuming every play ID is a URL. */
    public static List<Episode> parseEpisodes(String playFrom, String playUrl) {
        if (playUrl == null || playUrl.trim().isEmpty()) return Collections.emptyList();
        String[] lines = playUrl.split("\\$\\$\\$", -1);
        String[] names = playFrom == null ? new String[0] : playFrom.split("\\$\\$\\$", -1);
        ArrayList<Episode> result = new ArrayList<>();
        for (int line = 0; line < lines.length && line < MAX_LINES; line++) {
            String lineName = line < names.length ? names[line].trim() : "";
            if (lineName.isEmpty()) lineName = "线路 " + (line + 1);
            String[] entries = lines[line].split("#", -1);
            for (int i = 0; i < entries.length && i < MAX_EPISODES_PER_LINE; i++) {
                String entry = entries[i].trim();
                int separator = entry.indexOf('$');
                if (separator <= 0 || separator >= entry.length() - 1) continue;
                String name = entry.substring(0, separator).trim();
                String id = entry.substring(separator + 1).trim();
                if (name.isEmpty() || id.isEmpty() || id.length() > MAX_ID_LENGTH
                        || containsControlCharacters(id)) continue;
                // Reject dangerous schemes and credential-bearing URLs. Non-URL IDs
                // remain opaque data and are never interpreted as executable content.
                if (looksLikeScheme(id) && !isSafeHttpUrl(id)) continue;
                result.add(new Episode(lineName, name, id));
                if (result.size() >= MAX_LINES * MAX_EPISODES_PER_LINE) {
                    return Collections.unmodifiableList(result);
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** Accept only a direct HTTP(S) URL from the type=4 JSON play response. */
    public static String parsePlayResponse(String payload) throws Exception {
        if (payload == null || payload.trim().isEmpty()) {
            throw new IllegalArgumentException("empty T4 play response");
        }
        String body = payload.trim();
        if (isSafeHttpUrl(body)) return body;
        JSONObject root = new JSONObject(body);
        JSONObject data = root.optJSONObject("data");
        JSONObject result = root.optJSONObject("result");
        int parse = firstInt(root, data, result, "parse", 0);
        int jx = firstInt(root, data, result, "jx", 0);
        if (parse != 0 || jx != 0) {
            throw new IllegalArgumentException("T4 response requires an external parser; blocked for safety");
        }
        String url = firstString(root, data, result, "url");
        if (!isSafeHttpUrl(url)) {
            throw new IllegalArgumentException("T4 response did not contain a direct HTTP(S) media URL");
        }
        return url;
    }

    private static int firstInt(JSONObject root, JSONObject data, JSONObject result,
                                 String key, int fallback) {
        if (root != null && root.has(key)) return root.optInt(key, fallback);
        if (data != null && data.has(key)) return data.optInt(key, fallback);
        if (result != null && result.has(key)) return result.optInt(key, fallback);
        return fallback;
    }

    private static String firstString(JSONObject root, JSONObject data, JSONObject result,
                                      String key) {
        if (root != null && root.has(key)) return root.optString(key, "");
        if (data != null && data.has(key)) return data.optString(key, "");
        if (result != null && result.has(key)) return result.optString(key, "");
        return "";
    }

    private static boolean looksLikeScheme(String value) {
        int colon = value.indexOf(':');
        if (colon <= 0) return false;
        for (int i = 0; i < colon; i++) {
            char c = value.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '+' || c == '-' || c == '.')) return false;
        }
        return true;
    }

    private static boolean containsControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    private static boolean isSafeHttpUrl(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
