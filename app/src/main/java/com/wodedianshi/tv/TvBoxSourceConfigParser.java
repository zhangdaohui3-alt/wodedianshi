package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Stage-A importer for the native CMS subset of TVBox-style JSON configurations.
 *
 * Extension execution belongs to separate, replaceable engines. This parser
 * only normalizes source metadata; it is not a policy decision to omit future
 * JavaScript, XPath, spider, or isolated JAR compatibility.
 */
public final class TvBoxSourceConfigParser {
    public static final int MAX_CONFIG_CHARS = 2 * 1024 * 1024;
    public static final int MAX_SOURCES = 200;

    private TvBoxSourceConfigParser() {}

    public static final class Source {
        public final String key;
        public final String name;
        public final String api;
        public final String ext;
        public final boolean searchable;
        public final boolean quickSearch;
        public final boolean filterable;

        private Source(String key, String name, String api, String ext,
                       boolean searchable, boolean quickSearch, boolean filterable) {
            this.key = key;
            this.name = name;
            this.api = api;
            this.ext = ext;
            this.searchable = searchable;
            this.quickSearch = quickSearch;
            this.filterable = filterable;
        }
    }

    public static final class Result {
        public final List<Source> sources;
        public final int rejectedCount;

        private Result(List<Source> sources, int rejectedCount) {
            this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
            this.rejectedCount = rejectedCount;
        }
    }

    /**
     * Imports type-0 CMS-style sources with an absolute HTTP(S) API URL.
     * This is the Stage-A parser; later extension engines use separate adapters.
     */
    public static Result parse(String json) {
        if (json == null) {
            return new Result(Collections.emptyList(), 0);
        }
        // Enforce the size boundary before treating whitespace-only input as empty.
        if (json.length() > MAX_CONFIG_CHARS) {
            throw new IllegalArgumentException("影视源配置超过 2 MB 限制");
        }
        if (json.trim().isEmpty()) {
            return new Result(Collections.emptyList(), 0);
        }

        final JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (Exception malformed) {
            throw new IllegalArgumentException("不是有效的 JSON 影视源配置", malformed);
        }

        JSONArray sites = root.optJSONArray("sites");
        if (sites == null) {
            throw new IllegalArgumentException("配置中没有 sites 影视源列表");
        }

        ArrayList<Source> accepted = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        int rejected = 0;
        int count = Math.min(sites.length(), MAX_SOURCES);
        for (int i = 0; i < count; i++) {
            JSONObject item = sites.optJSONObject(i);
            if (item == null) {
                rejected++;
                continue;
            }
            int type = item.has("type") ? item.optInt("type", -1) : 0;
            String key = clean(item.optString("key", ""));
            String name = clean(item.optString("name", ""));
            String api = clean(item.optString("api", ""));
            String ext = item.opt("ext") == null || item.isNull("ext")
                    ? "" : String.valueOf(item.opt("ext"));

            if (type != 0 || key.isEmpty() || name.isEmpty()
                    || !isHttpEndpoint(api) || !seenKeys.add(key)) {
                rejected++;
                continue;
            }

            accepted.add(new Source(
                    key, name, api, ext,
                    item.optBoolean("searchable", true),
                    item.optBoolean("quickSearch", true),
                    item.optBoolean("filterable", true)));
        }
        rejected += Math.max(0, sites.length() - count);
        return new Result(accepted, rejected);
    }

    static boolean isHttpEndpoint(String value) {
        if (value == null || value.isEmpty()) return false;
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            return uri.isAbsolute() && uri.getHost() != null
                    && ("http".equalsIgnoreCase(scheme)
                    || "https".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
