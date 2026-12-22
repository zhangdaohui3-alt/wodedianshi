package com.wodedianshi.tv;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Collections;

/** Immutable, script-free description of one VOD catalogue source. */
public final class VodSourceDefinition {
    public enum Kind { CMS_JSON, CMS_XML, T4_HTTP, M3U, GITHUB_RAW, GITHUB_REPOSITORY }
    public enum Origin { BUILTIN, IMPORTED, MANUAL }

    public final String id;
    public final String name;
    public final String url;
    public final Kind kind;
    public final boolean enabled;
    /** TVBox type=4 HTTP extension payload; never executable code. */
    public final String extension;
    /** Non-executable HTTP request headers from the imported site configuration. */
    public final Map<String, String> requestHeaders;
    public final Origin origin;

    private VodSourceDefinition(String id, String name, String url, Kind kind, boolean enabled,
                                String extension, Map<String, String> requestHeaders, Origin origin) {
        this.id = id;
        this.name = name;
        this.url = url;
        this.kind = kind;
        this.enabled = enabled;
        this.extension = extension == null ? "" : extension;
        this.requestHeaders = requestHeaders == null ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(requestHeaders));
        this.origin = origin == null ? Origin.IMPORTED : origin;
    }

    public static VodSourceDefinition fromUrl(String rawUrl, String displayName) {
        return fromUrl(rawUrl, displayName, null);
    }

    /** Explicit protocol kind is used for TVBox type=0 XML entries. */
    public static VodSourceDefinition fromUrl(String rawUrl, String displayName, Kind requestedKind) {
        return fromUrl(rawUrl, displayName, requestedKind, "");
    }

    public static VodSourceDefinition fromUrl(String rawUrl, String displayName, Kind requestedKind, String extension) {
        return fromUrl(rawUrl, displayName, requestedKind, extension, Collections.emptyMap());
    }

    public static VodSourceDefinition fromUrl(String rawUrl, String displayName, Kind requestedKind,
                                              String extension, Map<String, String> requestHeaders) {
        String normalized = normalizeUrl(rawUrl);
        URI uri = URI.create(normalized);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();
        Kind kind;
        String lowerPath = path.toLowerCase(Locale.ROOT);
        if ("github.com".equals(host)) {
            String[] parts = path.split("/");
            if (parts.length >= 5 && "blob".equals(parts[3])) {
                normalized = githubBlobToRaw(uri, parts);
                kind = lowerPath.endsWith(".m3u") || lowerPath.endsWith(".m3u8")
                        ? Kind.M3U : Kind.GITHUB_RAW;
            } else {
                kind = Kind.GITHUB_REPOSITORY;
            }
        } else if (lowerPath.endsWith(".m3u") || lowerPath.endsWith(".m3u8")) {
            // Raw GitHub playlist files are playlists, not JSON config indexes.
            kind = Kind.M3U;
        } else if ("raw.githubusercontent.com".equals(host)) {
            kind = Kind.GITHUB_RAW;
        } else {
            kind = Kind.CMS_JSON;
        }
        if (requestedKind != null) {
            if (requestedKind == Kind.T4_HTTP) {
                if (kind != Kind.CMS_JSON) throw new IllegalArgumentException("T4 requires an HTTP API endpoint");
                kind = Kind.T4_HTTP;
            } else if (requestedKind == Kind.CMS_XML || requestedKind == Kind.CMS_JSON) {
                if (kind != Kind.CMS_JSON) throw new IllegalArgumentException("CMS kind requires an HTTP CMS endpoint");
                kind = requestedKind;
            } else if (requestedKind != kind) {
                throw new IllegalArgumentException("requested source kind does not match URL");
            }
        }
        String name = displayName == null ? "" : displayName.trim();
        if (name.isEmpty()) {
            String leaf = path.substring(path.lastIndexOf('/') + 1);
            name = leaf.isEmpty() ? host : leaf;
        }
        return new VodSourceDefinition(stableId(normalized), name, normalized, kind, true,
                extension, requestHeaders, Origin.IMPORTED);
    }

    /** Preserve the source identity and protocol while assigning its owning repository label. */
    public VodSourceDefinition withName(String value) {
        String label=value==null?"":value.trim();
        return new VodSourceDefinition(id,label.isEmpty()?name:label,url,kind,enabled,
                extension,requestHeaders,origin);
    }

    public VodSourceDefinition withEnabled(boolean value) {
        return new VodSourceDefinition(id, name, url, kind, value, extension, requestHeaders, origin);
    }

    public VodSourceDefinition withOrigin(Origin value) {
        return new VodSourceDefinition(id, name, url, kind, enabled, extension, requestHeaders,
                value == null ? Origin.IMPORTED : value);
    }

    public static String normalizeUrl(String raw) {
        if (raw == null || raw.trim().isEmpty()) throw new IllegalArgumentException("empty source URL");
        try {
            URI input = new URI(raw.trim()).normalize();
            String scheme = input.getScheme();
            String host = input.getHost();
            if (scheme == null || host == null
                    || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    || input.getUserInfo() != null) {
                throw new IllegalArgumentException("only public HTTP(S) source URLs are accepted");
            }
            // Keep the raw query intact. URI.getQuery() decodes reserved escapes
            // such as %26; rebuilding from that decoded value would turn token data
            // into new query parameters and silently corrupt authenticated endpoints.
            String path = input.getRawPath() == null ? "" : input.getRawPath();
            while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
            String authority = input.getRawAuthority();
            StringBuilder normalized = new StringBuilder()
                    .append(scheme.toLowerCase(Locale.ROOT)).append("://")
                    .append(authority.toLowerCase(Locale.ROOT)).append(path);
            if (input.getRawQuery() != null) normalized.append('?').append(input.getRawQuery());
            return new URI(normalized.toString()).toASCIIString();
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("invalid source URL", e);
        }
    }

    private static String githubBlobToRaw(URI uri, String[] parts) {
        // /owner/repo/blob/branch/path -> raw.githubusercontent.com/owner/repo/branch/path
        StringBuilder path = new StringBuilder();
        for (int i = 1; i < parts.length; i++) {
            if (i == 3) continue;
            path.append('/').append(parts[i]);
        }
        try {
            return new URI("https", null, "raw.githubusercontent.com", -1,
                    path.toString(), uri.getRawQuery(), null).toASCIIString();
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("invalid GitHub file URL", e);
        }
    }

    private static String stableId(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder("vodsrc:");
            for (int i = 0; i < 12; i++) out.append(String.format(Locale.ROOT, "%02x", digest[i]));
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
