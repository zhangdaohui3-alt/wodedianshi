package com.wodedianshi.tv;

/** Parses the stable source identity embedded in provider-owned VOD item IDs. */
public final class VodSourceIdentityPolicy {
    private static final String STABLE_ID_PREFIX = "vodsrc:";
    private static final int STABLE_ID_HEX_LENGTH = 24;

    private VodSourceIdentityPolicy() {}

    /**
     * Item IDs are formatted as provider-kind:source-id:provider-record-id.
     * Source IDs themselves contain a colon ("vodsrc:"), so splitting at the
     * second colon truncates them and incorrectly shares health state.
     */
    public static String sourceIdFromIdentifier(String identifier) {
        if (identifier == null) return "";
        int providerSeparator = identifier.indexOf(':');
        if (providerSeparator <= 0 || providerSeparator + 1 >= identifier.length()) return "";
        String provider = identifier.substring(0, providerSeparator);
        int sourceStart = providerSeparator + 1;
        if ("spider".equals(provider)) {
            int sourceEnd = identifier.indexOf(':', sourceStart);
            if (sourceEnd <= sourceStart) return "";
            String siteKey = identifier.substring(sourceStart, sourceEnd).trim();
            return siteKey.isEmpty() ? "" : "spider:" + siteKey;
        }
        if (!"cms".equals(provider) && !"t4".equals(provider) && !"m3u".equals(provider))
            return "";

        if (!identifier.startsWith(STABLE_ID_PREFIX, sourceStart)) return "";
        int sourceEnd = sourceStart + STABLE_ID_PREFIX.length() + STABLE_ID_HEX_LENGTH;
        if (sourceEnd >= identifier.length() || identifier.charAt(sourceEnd) != ':') return "";
        for (int i = sourceStart + STABLE_ID_PREFIX.length(); i < sourceEnd; i++) {
            char c = identifier.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return "";
        }
        return identifier.substring(sourceStart, sourceEnd);
    }
}
