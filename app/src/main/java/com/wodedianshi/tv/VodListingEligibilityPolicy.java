package com.wodedianshi.tv;

import java.net.MalformedURLException;
import java.net.URL;

/**
 * Admission gate for visible VOD cards and persisted VOD entries.
 *
 * This guarantees a direct HTTPS playback candidate exists and excludes
 * metadata-only and retired Library of Congress entries. It is not a claim
 * that a remote host will remain online or that a device decoder can play it.
 */
public final class VodListingEligibilityPolicy {
    private VodListingEligibilityPolicy() {}

    public static boolean isDisplayCandidate(String identifier, String playbackUrl) {
        if (identifier == null || identifier.trim().isEmpty()
                || playbackUrl == null || playbackUrl.trim().isEmpty()) return false;
        String id = identifier.trim().toLowerCase(java.util.Locale.ROOT);
        if (id.startsWith("meta:") || id.startsWith("loc:")) return false;
        try {
            URL url = new URL(playbackUrl.trim());
            return "https".equalsIgnoreCase(url.getProtocol())
                    && url.getHost() != null && !url.getHost().trim().isEmpty();
        } catch (MalformedURLException invalid) {
            return false;
        }
    }
}
