package com.wodedianshi.tv;

/** Validation rules for persisted playlist provenance. */
public final class PlaylistSourceIdentityPolicy {
    private static final char[] HEX="0123456789abcdef".toCharArray();
    public static final String AMBIGUOUS_ID = "__ambiguous__";
    private PlaylistSourceIdentityPolicy() {}

    /** Stable, non-reversible identity for an imported playlist origin. */
    public static String customId(String origin) {
        if (origin == null || origin.trim().isEmpty()) return "";
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(origin.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder("custom.");
            for (byte item : digest) {
                int b = item & 0xff;
                value.append(HEX[b >>> 4]).append(HEX[b & 0x0f]);
            }
            return value.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    /** Empty legacy identity and conflicting-feed marker are never replayable. */
    public static boolean isUsable(String sourceId) {
        if (sourceId == null) return false;
        String value = sourceId.trim();
        return !value.isEmpty() && !AMBIGUOUS_ID.equals(value);
    }
}
