package com.wodedianshi.tv;

import java.net.URI;
import java.util.Locale;

/**
 * Conservative compatibility boundary for the first TVBox CMS integration.
 *
 * This policy describes what the app may import; it does not claim that a source
 * or returned media URL is reachable or playable. Network probing and playback
 * health remain responsibilities of the runtime pipeline.
 */
public final class TVBoxSourcePolicy {
    private TVBoxSourcePolicy() {}

    /**
     * First-pass CMS compatibility only. TVBox forks do not share perfectly
     * consistent type semantics, so Spider/JAR and unknown types stay excluded.
     */
    public static boolean supportsCmsType(String type) {
        if (type == null) return false;
        String normalized = type.trim();
        return "0".equals(normalized) || "1".equals(normalized) || "4".equals(normalized);
    }

    /** A source must explicitly permit search; absent/false values stay disabled. */
    public static boolean isSearchEnabled(boolean configuredSearchable) {
        return configuredSearchable;
    }

    /**
     * Validates that a configured CMS API is an absolute HTTP(S) endpoint.
     * This is syntax validation only, not a network availability check.
     */
    public static boolean isHttpEndpoint(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = new URI(value.trim());
            String scheme = uri.getScheme();
            return uri.isAbsolute()
                    && uri.getHost() != null
                    && scheme != null
                    && ("http".equalsIgnoreCase(scheme)
                        || "https".equalsIgnoreCase(scheme));
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Rejects empty, relative, malformed and metadata-only pseudo references.
     * The result is only a candidate URI; the player health gate must still
     * establish actual output before the UI calls it playable.
     */
    public static boolean isPlaybackUriCandidate(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        String candidate = value.trim();
        try {
            URI uri = new URI(candidate);
            String scheme = uri.getScheme();
            if (!uri.isAbsolute() || scheme == null) return false;
            String normalized = scheme.toLowerCase(Locale.ROOT);
            if ("meta".equals(normalized) || "javascript".equals(normalized)
                    || "data".equals(normalized)) return false;
            if ("http".equals(normalized) || "https".equals(normalized)
                    || "rtsp".equals(normalized) || "rtmp".equals(normalized)
                    || "rtmps".equals(normalized)) {
                return uri.getHost() != null;
            }
            return "file".equals(normalized) || "content".equals(normalized);
        } catch (Exception ignored) {
            return false;
        }
    }
}
