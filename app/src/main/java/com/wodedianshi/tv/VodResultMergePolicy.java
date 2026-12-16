package com.wodedianshi.tv;

/** Deterministic preference when multiple providers return the same title. */
public final class VodResultMergePolicy {
    private VodResultMergePolicy() {}

    /** Accept direct HTTP(S)/RTSP candidates. This is a shape check, not a health probe. */
    public static boolean isDisplayableDirectCandidate(String identifier, String url) {
        if (identifier == null || identifier.trim().isEmpty() || url == null) return false;
        try {
            java.net.URI uri = java.net.URI.create(url.trim());
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme)
                    || "https".equalsIgnoreCase(scheme)
                    || "rtsp".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    /** A playable direct result may replace metadata-only data, never the reverse. */
    public static boolean shouldReplace(boolean existingPlayable, boolean incomingPlayable) {
        return !existingPlayable && incomingPlayable;
    }
}
