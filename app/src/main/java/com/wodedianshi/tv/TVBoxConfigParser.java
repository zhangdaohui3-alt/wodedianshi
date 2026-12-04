package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Parses the public TVBox-style CMS source list into a small, validated model.
 * This parser intentionally does not load Spider/JAR code or fetch remote config.
 */
public final class TVBoxConfigParser {
    private TVBoxConfigParser() {}

    public static final class Site {
        public final String key;
        public final String name;
        public final String type;
        public final String api;
        public final boolean searchable;
        public final boolean quickSearch;
        public final boolean filterable;
        public final String playUrl;
        public final String ext;
        public final String playerType;
        public final Map<String, String> headers;

        private Site(String key, String name, String type, String api,
                     boolean searchable, boolean quickSearch, boolean filterable,
                     String playUrl, String ext, String playerType, Map<String, String> headers) {
            this.key = key;
            this.name = name;
            this.type = type;
            this.api = api;
            this.searchable = searchable;
            this.quickSearch = quickSearch;
            this.filterable = filterable;
            this.playUrl = playUrl;
            this.ext = ext;
            this.playerType = playerType;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        }
    }

    public static final class Config {
        public final List<Site> sites;

        private Config(List<Site> sites) {
            this.sites = Collections.unmodifiableList(new ArrayList<>(sites));
        }
    }

    /**
     * Accepts a TVBox JSON object containing a sites array. Invalid individual
     * entries are skipped; malformed top-level JSON is reported to the caller.
     */
    public static Config parse(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("TVBox config is empty");
        }
        try {
            JSONObject root = new JSONObject(json);
            JSONArray array = root.optJSONArray("sites");
            if (array == null) {
                throw new IllegalArgumentException("TVBox config has no sites array");
            }

            List<Site> sites = new ArrayList<>();
            Set<String> keys = new HashSet<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;

                String key = text(item, "key");
                String name = text(item, "name");
                String type = scalarText(item, "type");
                String api = text(item, "api");

                if (key.isEmpty() || name.isEmpty()
                        || !TVBoxSourcePolicy.supportsCmsType(type)
                        || !TVBoxSourcePolicy.isHttpEndpoint(api)
                        || !keys.add(key)) {
                    continue;
                }

                boolean searchable = item.optBoolean("searchable", false);
                boolean quickSearch = item.optBoolean("quickSearch", false);
                boolean filterable = item.optBoolean("filterable", false);
                String playUrl = text(item, "playUrl");
                String ext = scalarText(item, "ext");
                String playerType = scalarText(item, "playerType");
                Map<String, String> headers = readHeaders(item.optJSONObject("header"));

                sites.add(new Site(key, name, type.trim(), api.trim(),
                        searchable, quickSearch, filterable,
                        playUrl, ext, playerType, headers));
            }
            return new Config(sites);
        } catch (JSONException error) {
            throw new IllegalArgumentException("Malformed TVBox JSON config", error);
        }
    }

    private static Map<String, String> readHeaders(JSONObject object) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (object == null) return headers;
        java.util.Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            String value = text(object, key);
            String name = key == null ? "" : key.trim();
            if (name.isEmpty() || value.isEmpty()
                    || name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0
                    || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) continue;
            headers.put(name, value);
        }
        return headers;
    }

    private static String text(JSONObject object, String key) {
        Object value = object.opt(key);
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static String scalarText(JSONObject object, String key) {
        Object value = object.opt(key);
        if (value instanceof String || value instanceof Number) {
            return String.valueOf(value).trim();
        }
        return "";
    }
}
