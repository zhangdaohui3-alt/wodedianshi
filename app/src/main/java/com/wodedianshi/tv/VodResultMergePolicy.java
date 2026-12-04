package com.wodedianshi.tv;

/** Deterministic preference when multiple providers return the same title. */
public final class VodResultMergePolicy {
    private VodResultMergePolicy() {}

    /** Only a direct HTTPS media candidate belongs in the playable catalogue.
     * This is a URL-shape gate, not proof that the remote server is currently healthy. */
    public static boolean isDisplayableDirectCandidate(String identifier, String url) {
        return identifier != null && !identifier.trim().isEmpty()
                && !identifier.startsWith("meta:")
                && url != null && url.trim().startsWith("https://");
    }

    /** A playable direct result may replace metadata-only data, never the reverse. */
    public static boolean shouldReplace(boolean existingPlayable, boolean incomingPlayable) {
        return !existingPlayable && incomingPlayable;
    }
}
