package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Bounded, non-executable importer for common TVBox-style source definitions.
 *
 * Supports the conventional top-level "sites" array and direct M3U source
 * descriptors. It deliberately does not load jars, scripts, spider code,
 * arbitrary headers or remote executable extensions.
 */
public final class VodSourceDefinitionParser {
    public static final int MAX_INPUT_CHARS = 1024 * 1024;
    public static final int MAX_SOURCES = 256;
    private static final int MAX_FIELD_CHARS = 4096;

    public enum Kind { TVBOX_API, M3U_PLAYLIST, INTERNET_ARCHIVE }

    public static final class Source {
        public final String id;
        public final String name;
        public final String key;
        public final String endpoint;
        public final Kind kind;
        public final boolean searchable;
        public final boolean quickSearch;
        public final boolean filterable;
        public final String categories;
        public final String playUrl;

        private Source(String id, String name, String key, String endpoint, Kind kind,
                       boolean searchable, boolean quickSearch, boolean filterable,
                       String categories, String playUrl) {
            this.id = id;
            this.name = name;
            this.key = key;
            this.endpoint = endpoint;
            this.kind = kind;
            this.searchable = searchable;
            this.quickSearch = quickSearch;
            this.filterable = filterable;
            this.categories = categories;
            this.playUrl = playUrl;
        }
    }

    public static final class Result {
        public final List<Source> sources;
        public final int rejectedCount;
        public final String error;

        private Result(List<Source> sources, int rejectedCount, String error) {
            this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
            this.rejectedCount = rejectedCount;
            this.error = error;
        }

        public boolean isUsable() { return !sources.isEmpty(); }
    }

    private VodSourceDefinitionParser() { }

    /** Parse a standard TVBox config object containing a "sites" array. */
    public static Result parseTvBoxConfig(String raw) {
        if (raw == null || raw.trim().isEmpty()) return failure("配置内容为空");
        if (raw.length() > MAX_INPUT_CHARS) return failure("配置超过 1 MiB 限制");
        final JSONObject root;
        try {
            root = new JSONObject(raw);
        } catch (org.json.JSONException | RuntimeException malformed) {
            return failure("不是有效的 JSON 配置");
        }
        JSONArray sites = root.optJSONArray("sites");
        if (sites == null) return failure("配置缺少 sites 数组");

        ArrayList<Source> accepted = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        int rejected = 0;
        int count = Math.min(sites.length(), MAX_SOURCES);
        for (int i = 0; i < count; i++) {
            JSONObject item = sites.optJSONObject(i);
            Source source = item == null ? null : parseSite(item);
            if (source == null || seen.put(source.id, Boolean.TRUE) != null) {
                rejected++;
                continue;
            }
            accepted.add(source);
        }
        rejected += Math.max(0, sites.length() - MAX_SOURCES);
        return new Result(accepted, rejected, accepted.isEmpty() ? "没有可用的影视 API 来源" : "");
    }

    /** Build a single-source descriptor for a directly supplied playlist URL. */
    public static Result parseM3uUrl(String rawUrl, String displayName) {
        String endpoint = safe(rawUrl);
        if (!isHttpEndpoint(endpoint)) return failure("M3U 地址必须是有效的 HTTP 或 HTTPS URL");
        String name = bounded(displayName, "M3U 播放列表");
        Source source = create(name, "m3u:" + endpoint, endpoint, Kind.M3U_PLAYLIST,
                true, false, false, "", "");
        return new Result(Collections.singletonList(source), 0, "");
    }

    private static Source parseSite(JSONObject item) {
        String endpoint = bounded(item.optString("api", ""), "");
        String name = bounded(item.optString("name", ""), "");
        String key = bounded(item.optString("key", ""), "");
        if (endpoint.isEmpty() || name.isEmpty() || key.isEmpty()
                || !isHttpEndpoint(endpoint)) return null;

        String type = bounded(item.optString("type", "1"), "1").toLowerCase(Locale.ROOT);
        // "1" is the common CMS API convention. Unknown types are rejected
        // rather than guessed, and remote jar/spider execution is not supported.
        if (!("1".equals(type) || "cms".equals(type)
                || "json".equals(type))) return null;

        String playUrl = bounded(item.optString("playUrl", ""), "");
        if (!playUrl.isEmpty() && !isHttpEndpoint(playUrl)) playUrl = "";
        return create(name, key, endpoint, Kind.TVBOX_API,
                booleanValue(item, "searchable", true),
                booleanValue(item, "quickSearch", true),
                booleanValue(item, "filterable", true),
                bounded(item.optString("categories", ""), ""), playUrl);
    }

    /** Rehydrates only parser-issued stable identities from the local Room store. */
    public static Source restorePersisted(String id, String name, String key, String endpoint,
            String kindName, boolean searchable, boolean quickSearch, boolean filterable,
            String categories, String playUrl) {
        String cleanId=safe(id), cleanName=bounded(name,""), cleanKey=bounded(key,"");
        String cleanEndpoint=bounded(endpoint,""), cleanKind=bounded(kindName,"").toUpperCase(Locale.ROOT);
        final Kind kind;
        try { kind=Kind.valueOf(cleanKind); }
        catch(RuntimeException invalid) { throw new IllegalArgumentException("未知影视来源类型"); }
        if(cleanName.isEmpty() || cleanKey.isEmpty() || !isHttpEndpoint(cleanEndpoint))
            throw new IllegalArgumentException("本地影视来源记录无效");
        String cleanPlayUrl=bounded(playUrl,"");
        if(!cleanPlayUrl.isEmpty() && !isHttpEndpoint(cleanPlayUrl)) cleanPlayUrl="";
        Source restored=create(cleanName,cleanKey,cleanEndpoint,kind,searchable,quickSearch,
                filterable,bounded(categories,""),cleanPlayUrl);
        if(cleanId.isEmpty() || !cleanId.equals(restored.id))
            throw new IllegalArgumentException("影视来源身份校验失败");
        return restored;
    }

    private static Source create(String name, String key, String endpoint, Kind kind,
                                 boolean searchable, boolean quickSearch, boolean filterable,
                                 String categories, String playUrl) {
        String identity = kind.name().toLowerCase(Locale.ROOT) + "|" + key + "|" + endpoint;
        String id = "vodsrc-" + sha256(identity);
        return new Source(id, name, key, endpoint, kind, searchable,
                quickSearch, filterable, categories, playUrl);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static boolean booleanValue(JSONObject item, String field, boolean fallback) {
        Object value = item.opt(field);
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        if (value instanceof String) {
            String text = ((String) value).trim().toLowerCase(Locale.ROOT);
            if ("1".equals(text) || "true".equals(text) || "yes".equals(text)) return true;
            if ("0".equals(text) || "false".equals(text) || "no".equals(text)) return false;
        }
        return fallback;
    }

    private static boolean isHttpEndpoint(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_FIELD_CHARS) return false;
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            return scheme != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && !uri.getHost().trim().isEmpty()
                    && uri.getUserInfo() == null;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static String bounded(String value, String fallback) {
        String clean = safe(value);
        if (clean.isEmpty()) clean = fallback;
        return clean.length() > MAX_FIELD_CHARS ? clean.substring(0, MAX_FIELD_CHARS) : clean;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static Result failure(String message) {
        return new Result(Collections.<Source>emptyList(), 0, message);
    }
}
