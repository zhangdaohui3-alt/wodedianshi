package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Extracts safe, script-free CMS/T4/M3U entries from public GitHub TVBox-style
 * configuration files. Candidates are always stored disabled until the user
 * explicitly enables them; public visibility is not treated as playback-rights approval.
 */
public final class VodGitHubConfigCandidatePolicy {
    private static final int MAX_SOURCES = 100;
    private static final Pattern ADULT_TOKEN =
            Pattern.compile("(?i)\\b(av|jav|porn|xxx|sex|adult)\\b");

    private VodGitHubConfigCandidatePolicy() {}

    public static List<VodSourceDefinition> parse(String json) {
        LinkedHashMap<String, VodSourceDefinition> accepted = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty()) return new ArrayList<>();
        try {
            String originalPayload = json.trim();
            if (hasNonPublicNotice(originalPayload)) return new ArrayList<>();
            String value = decodeIfBase64(originalPayload);
            if (hasNonPublicNotice(value)) return new ArrayList<>();
            value = stripTrailingCommas(stripJsonComments(value)).trim();
            JSONArray rows;
            if (value.startsWith("[")) rows = new JSONArray(value);
            else {
                JSONObject root = new JSONObject(value);
                rows = root.optJSONArray("sites");
                if (rows == null) rows = root.optJSONArray("sources");
                if (rows == null) rows = root.optJSONArray("records");
            }
            if (rows == null) return new ArrayList<>();

            JSONArray safeRows = new JSONArray();
            for (int i = 0; i < rows.length() && safeRows.length() < MAX_SOURCES; i++) {
                Object raw = rows.opt(i);
                if (raw instanceof String) {
                    String address = ((String) raw).trim();
                    if (isM3u(address) && isSafeHttps(address) && !looksAdult(address)) {
                        safeRows.put(new JSONObject().put("name", "M3U候选")
                                .put("api", address));
                    }
                    continue;
                }
                if (!(raw instanceof JSONObject)) continue;
                JSONObject outer = (JSONObject) raw;
                JSONObject nested = outer.optJSONObject("site");
                JSONObject row = nested == null ? new JSONObject(outer.toString())
                        : new JSONObject(nested.toString());
                if (nested != null) {
                    copyIfMissing(outer, row, "type");
                    copyIfMissing(outer, row, "name");
                    copyIfMissing(outer, row, "key");
                    copyIfMissing(outer, row, "searchable");
                }

                String name = first(row, "name", "key", "title");
                String address = first(row, "api", "url", "source");
                if (address.isEmpty() || !isSafeHttps(address) || looksAdult(name + " " + address)
                        || containsSensitiveCredentials(row, address))
                    continue;

                boolean m3u = isM3u(address);
                int type = parseType(row.opt("type"));
                if (m3u) {
                    if (type != -1) continue;
                } else if (type != 0 && type != 1 && type != 4) {
                    // In particular, type=3 Spider/XPath sources are never imported.
                    continue;
                }
                String searchable = row.optString("searchable", "1").trim();
                if ("0".equals(searchable) || "false".equalsIgnoreCase(searchable)) continue;
                String extension = row.optString("ext", "");
                if (containsExecutableReference(extension)) continue;
                safeRows.put(row);
            }
            if (safeRows.length() == 0) return new ArrayList<>();
            JSONObject filtered = new JSONObject().put("sites", safeRows);
            VodSourceImportParser.Result parsed = VodSourceImportParser.parse(filtered.toString());
            for (VodSourceDefinition source : parsed.sources) {
                if (source == null || !isSupported(source.kind)
                        || !isSafeHttps(source.url) || looksAdult(source.name + " " + source.url))
                    continue;
                String displayName = source.name.startsWith("GitHub候选·")
                        ? source.name : "GitHub候选·" + source.name;
                VodSourceDefinition candidate = VodSourceDefinition.fromUrl(
                        source.url, displayName, source.kind, source.extension,
                        source.requestHeaders).withEnabled(false);
                accepted.putIfAbsent(candidate.id, candidate);
            }
        } catch (Exception ignored) {
            // A malformed or unexpected public repository config is not a source.
        }
        return new ArrayList<>(accepted.values());
    }

    private static boolean hasNonPublicNotice(String value) {
        if (value == null) return false;
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains("本配置不公开") || lower.contains("请勿公开")
                || lower.contains("不得公开") || lower.contains("not for redistribution")
                || lower.contains("do not distribute") || lower.contains("confidential");
    }

    /** Supports common TVBox base64 markers without ever executing the decoded payload. */
    private static String decodeIfBase64(String value) {
        String payload = value == null ? "" : value.trim();
        if (payload.startsWith("YmFzZTY0**")) payload = payload.substring("YmFzZTY0**".length());
        else if (payload.startsWith("base64**")) payload = payload.substring("base64**".length());
        else if (payload.startsWith("base64://")) payload = payload.substring("base64://".length());
        else if (payload.startsWith("{") || payload.startsWith("[")) return payload;
        else if (payload.length() < 64 || !payload.matches("[A-Za-z0-9_+/=\\-\\s]+"))
            return payload;
        try {
            byte[] decoded = decodeBase64(payload);
            String text = new String(decoded, StandardCharsets.UTF_8).trim();
            return text.startsWith("{") || text.startsWith("[") ? text : value;
        } catch (RuntimeException invalid) {
            return value;
        }
    }

    private static byte[] decodeBase64(String value) {
        final String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        String input = value.replaceAll("\\s", "").replace('-', '+').replace('_', '/');
        ByteArrayOutputStream output = new ByteArrayOutputStream(input.length() * 3 / 4);
        int buffer = 0, bits = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '=') break;
            int digit = alphabet.indexOf(c);
            if (digit < 0) throw new IllegalArgumentException("invalid base64");
            buffer = (buffer << 6) | digit;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                output.write((buffer >> bits) & 0xff);
            }
        }
        return output.toByteArray();
    }

    /** Removes // and block comments only outside quoted JSON strings. */
    private static String stripJsonComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean quoted = false, escaped = false, lineComment = false, blockComment = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
            if (lineComment) {
                if (c == '\n' || c == '\r') { lineComment = false; out.append(c); }
                continue;
            }
            if (blockComment) {
                if (c == '*' && next == '/') { blockComment = false; i++; }
                else if (c == '\n' || c == '\r') out.append(c);
                continue;
            }
            if (quoted) {
                out.append(c);
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') quoted = false;
                continue;
            }
            if (c == '"') { quoted = true; out.append(c); }
            else if (c == '/' && next == '/') { lineComment = true; i++; }
            else if (c == '/' && next == '*') { blockComment = true; i++; }
            else out.append(c);
        }
        return out.toString();
    }

    /** Removes a trailing comma before } or ] while preserving quoted text. */
    private static String stripTrailingCommas(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean quoted = false, escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (quoted) {
                out.append(c);
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') quoted = false;
                continue;
            }
            if (c == '"') { quoted = true; out.append(c); continue; }
            if (c == ',') {
                int next = i + 1;
                while (next < source.length() && Character.isWhitespace(source.charAt(next))) next++;
                if (next < source.length() && (source.charAt(next) == '}' || source.charAt(next) == ']'))
                    continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static void copyIfMissing(JSONObject from, JSONObject to, String key)
            throws org.json.JSONException {
        if (!to.has(key) && from.has(key)) to.put(key, from.get(key));
    }

    private static int parseType(Object raw) {
        if (raw == null || raw == JSONObject.NULL) return -1;
        try { return Integer.parseInt(String.valueOf(raw).trim()); }
        catch (RuntimeException invalid) { return -1; }
    }

    private static String first(JSONObject row, String... keys) {
        for (String key : keys) {
            String value = row.optString(key, "").trim();
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static boolean isM3u(String address) {
        if (address == null) return false;
        String path = address.toLowerCase(Locale.ROOT).split("[?#]", 2)[0];
        return path.endsWith(".m3u") || path.endsWith(".m3u8");
    }

    private static boolean isSafeHttps(String address) {
        try {
            URI uri = URI.create(address == null ? "" : address.trim());
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static boolean containsExecutableReference(String value) {
        if (value == null) return false;
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains(".jar") || lower.contains(".js")
                || lower.contains(".py") || lower.contains("spider=");
    }

    private static boolean containsSensitiveCredentials(JSONObject row, String address) {
        String lowerUrl = address.toLowerCase(Locale.ROOT);
        if (lowerUrl.matches(".*[?&](access_token|api_key|apikey|token|secret|password|auth)=[^&]+.*"))
            return true;
        Object rawHeaders = row.opt("header");
        if (rawHeaders == null) rawHeaders = row.opt("headers");
        JSONObject headers = rawHeaders instanceof JSONObject ? (JSONObject) rawHeaders : null;
        if (headers == null && rawHeaders instanceof String) {
            try { headers = new JSONObject((String) rawHeaders); }
            catch (Exception ignored) { return true; }
        }
        if (headers != null) {
            JSONArray names = headers.names();
            if (names != null) for (int i = 0; i < names.length(); i++) {
                String name = names.optString(i, "").toLowerCase(Locale.ROOT);
                if ("authorization".equals(name) || "proxy-authorization".equals(name)
                        || "cookie".equals(name) || "set-cookie".equals(name)
                        || "x-api-key".equals(name) || "api-key".equals(name)
                        || "access-token".equals(name)) return true;
            }
        }
        return false;
    }

    private static boolean looksAdult(String value) {
        if (value == null) return false;
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains("18+") || lower.contains("18plus") || lower.contains("成人")
                || lower.contains("色情") || lower.contains("情色")
                || lower.contains("无码") || lower.contains("有码")
                || lower.contains("福利") || lower.contains("成人视频")
                || ADULT_TOKEN.matcher(lower).find();
    }

    private static boolean isSupported(VodSourceDefinition.Kind kind) {
        return kind == VodSourceDefinition.Kind.CMS_JSON
                || kind == VodSourceDefinition.Kind.CMS_XML
                || kind == VodSourceDefinition.Kind.T4_HTTP
                || kind == VodSourceDefinition.Kind.M3U;
    }
}
