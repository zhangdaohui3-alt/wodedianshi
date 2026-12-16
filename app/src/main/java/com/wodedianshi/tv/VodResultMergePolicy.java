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

    /**
     * A VOD item is displayable when it has a direct HTTP(S) URL or a safe
     * T4 HTTP playback tuple that can be resolved only after the user selects it.
     * Opaque T4 IDs are not media URLs and must never be passed to a player.
     */
    public static boolean isDisplayableCandidate(String identifier, String url,
                                                  String t4Api, String t4PlayFlag,
                                                  String t4PlayId) {
        if (isDisplayableDirectCandidate(identifier, url)) return true;
        if (identifier == null || !identifier.startsWith("t4:")
                || t4Api == null || t4PlayFlag == null || t4PlayId == null
                || t4PlayFlag.trim().isEmpty() || t4PlayId.trim().isEmpty()
                || t4PlayFlag.length() > 256 || t4PlayId.length() > 4096
                || containsControls(t4PlayFlag) || containsControls(t4PlayId)) return false;
        try {
            URI api = URI.create(t4Api.trim());
            String scheme = api.getScheme();
            return api.getHost() != null && api.getUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    /**
     * Catalogue cards may be metadata-only CMS records when the provider exposes
     * playback routes only from its detail endpoint. Such rows are selectable
     * for lazy detail resolution, but are not direct playback candidates.
     */
    public static boolean isDisplayableCatalogueItem(String identifier, String title,
                                                       String url, String t4Api,
                                                       String t4PlayFlag, String t4PlayId) {
        if (title == null || title.trim().isEmpty()) return false;
        if (isDisplayableCandidate(identifier, url, t4Api, t4PlayFlag, t4PlayId)) return true;
        if (isSpiderIdentity(identifier)) return true;
        if (identifier == null || !identifier.startsWith("cms:")) return false;
        String sourceId = VodSourceIdentityPolicy.sourceIdFromIdentifier(identifier);
        if (sourceId.isEmpty()) return false;
        int marker = identifier.indexOf(sourceId);
        int recordStart = marker + sourceId.length() + 1;
        return marker >= 0 && recordStart > marker && recordStart < identifier.length()
                && !identifier.substring(recordStart).trim().isEmpty();
    }

    private static boolean isSpiderIdentity(String identifier) {
        if (identifier == null || !identifier.startsWith("spider:")) return false;
        String[] parts = identifier.split(":", -1);
        if (parts.length != 3 && parts.length != 5) return false;
        if (parts[1].isEmpty() || !parts[1].matches("[A-Za-z0-9_.-]{1,128}")) return false;
        for (int i = 2; i < parts.length; i++)
            if (parts[i].isEmpty() || !parts[i].matches("[A-Za-z0-9_-]{1,8192}")) return false;
        return true;
    }

    private static boolean containsControls(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    /** True only when a catalogue row carries a concrete direct URL or a safely parseable route. */
    public static boolean hasPlayableRoute(String identifier, String url,
                                           String t4Api, String t4PlayFlag, String t4PlayId,
                                           String cmsPlayFrom, String cmsPlayUrl) {
        if (isDisplayableDirectCandidate(identifier, url)) return true;
        if (isDisplayableCandidate(identifier, url, t4Api, t4PlayFlag, t4PlayId)) return true;
        if (isSpiderIdentity(identifier)) return true; // Detail/playerContent resolves opaque IDs.
        return identifier != null && identifier.startsWith("cms:")
                && VodPlaybackSourceParser.parse(cmsPlayFrom, cmsPlayUrl).episodeCount() > 0;
    }

    /** A playable direct result may replace metadata-only data, never the reverse. */
    public static boolean shouldReplace(boolean existingPlayable, boolean incomingPlayable) {
        return !existingPlayable && incomingPlayable;
    }
}
