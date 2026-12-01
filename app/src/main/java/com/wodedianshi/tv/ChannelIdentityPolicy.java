package com.wodedianshi.tv;

import java.util.Locale;

/**
 * Conservative cross-feed channel identity.
 *
 * Recognized CCTV/satellite identities keep their established keys. Other
 * channels may share backups across hosts only when a sufficiently specific
 * tvg-id is present; display names alone are not strong enough to merge local
 * stations from different cities or providers.
 */
public final class ChannelIdentityPolicy {
    private ChannelIdentityPolicy() {}

    static String identity(String broadcaster, String tvgId, String fallbackIdentity) {
        return identity(broadcaster, tvgId, fallbackIdentity, "");
    }

    static String identity(String broadcaster, String tvgId, String fallbackIdentity,
                           String localStationIdentity) {
        String known = broadcasterIdentity(broadcaster);
        if (!known.isEmpty()) return known;

        // For a confidently identified Chinese city station, provider-specific
        // tvg-id namespaces are weaker than the shared province + station label.
        // This joins backups published by different feeds without merging
        // ambiguous city names or generic "新闻综合" labels.
        if (localStationIdentity != null && !localStationIdentity.isEmpty()) {
            return localStationIdentity;
        }
        String stableId = normalizeTvgId(tvgId);
        if (!stableId.isEmpty()) return "tvgid:" + stableId;
        return fallbackIdentity == null ? "" : fallbackIdentity;
    }

    /** The established broadcaster keys take precedence over all other metadata. */
    static String broadcasterIdentity(String broadcaster) {
        String canonical = broadcaster == null ? "" : broadcaster.trim();
        if (canonical.startsWith("CCTV-")) return canonical + "|cctv";
        if (canonical.endsWith("卫视")) return canonical.toLowerCase(Locale.ROOT) + "|satellite";
        return "";
    }

    /** Backward-compatible entry point for callers with only display and EPG names. */
    public static String localStationIdentity(String name, String tvgName) {
        return localStationIdentity(name, tvgName, "", "");
    }

    /** Resolve local-station identity using the complete M3U metadata tuple. */
    public static String localStationIdentity(String name, String tvgName,
            String tvgId, String group) {
        return LocalStationDirectoryPolicy.identity(name, tvgName, tvgId, group);
    }

    /**
     * Reject short or purely numeric IDs: feeds sometimes use generic values
     * such as "1" or "101" for unrelated channels. Keep punctuation because
     * provider namespaces (for example FJTV.FUZHOU) are meaningful.
     */
    static String normalizeTvgId(String value) {
        if (value == null) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (normalized.length() < 4 || !normalized.matches(".*[a-z\\u4e00-\\u9fff].*")) return "";
        return normalized;
    }
}
