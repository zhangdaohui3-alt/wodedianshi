package com.wodedianshi.tv;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Stable watch-history identity for a CMS episode, independent of provider route ordering. */
public final class VodCmsEpisodeIdentityPolicy {
    private static final String SUFFIX = "|episode|";

    private VodCmsEpisodeIdentityPolicy() {}

    public static String buildIdentifier(String parentIdentifier, String episodeName) {
        if (parentIdentifier == null || parentIdentifier.trim().isEmpty()) return "";
        String parent = parentIdentifier.trim();
        int previousEpisode = parent.indexOf(SUFFIX);
        if (previousEpisode >= 0) parent = parent.substring(0, previousEpisode);
        String normalized = episodeName == null ? "" :
                episodeName.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return "";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder(32);
            for (int i = 0; i < 16; i++) {
                int value = digest[i] & 0xff;
                key.append(Character.forDigit((value >>> 4) & 0xf, 16));
                key.append(Character.forDigit(value & 0xf, 16));
            }
            return parent + SUFFIX + key;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Android runtime", impossible);
        }
    }
}
