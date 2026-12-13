package com.wodedianshi.tv;

/** Deterministic preference when multiple providers return the same title. */
public final class VodResultMergePolicy {
    private VodResultMergePolicy() {}

    /** Only a direct HTTP(S) media candidate belongs in the playable catalogue.
     * This is a URL-shape gate, not proof that the remote server is currently healthy. */
    public static boolean isDisplayableDirectCandidate(String identifier, String url) {
        if (identifier == null || identifier.trim().isEmpty()
                || identifier.startsWith("meta:") || url == null) return false;
        String candidate = url.trim();
        return candidate.regionMatches(true, 0, "https://", 0, 8)
                || candidate.regionMatches(true, 0, "http://", 0, 7);
    }

    /** A playable direct result may replace metadata-only data, never the reverse. */
    public static boolean shouldReplace(boolean existingPlayable, boolean incomingPlayable) {
        return !existingPlayable && incomingPlayable;
    }
}
