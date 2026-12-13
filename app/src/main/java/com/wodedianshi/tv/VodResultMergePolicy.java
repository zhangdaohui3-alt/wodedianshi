package com.wodedianshi.tv;

import java.net.URI;

/** Deterministic preference when multiple providers return the same title. */
public final class VodResultMergePolicy {
    private VodResultMergePolicy() {}

    /** Only a direct HTTP(S) media candidate belongs in the playable catalogue.
     * This is a URL-shape gate, not proof that the remote server is currently healthy. */
    public static boolean isDisplayableDirectCandidate(String identifier, String url) {
        if (identifier == null || identifier.trim().isEmpty()
                || identifier.startsWith("meta:") || url == null) return false;
        String candidate = url.trim();
        try {
            URI parsed = URI.create(candidate);
            String scheme = parsed.getScheme();
            return parsed.getHost() != null && parsed.getUserInfo() == null
                    && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** A playable direct result may replace metadata-only data, never the reverse. */
    public static boolean shouldReplace(boolean existingPlayable, boolean incomingPlayable) {
        return !existingPlayable && incomingPlayable;
    }
}
