package com.wodedianshi.tv;

/**
 * Pure decision policy for LibVLC VOD fallback and its bounded decoder retry.
 * Decoder changes cannot repair a request that LibVLC cannot authenticate.
 */
public final class VodLibVlcRetryPolicy {
    private VodLibVlcRetryPolicy() { }

    public static boolean canForwardRequestHeaders(String unsupportedHeaderNames) {
        return unsupportedHeaderNames == null || unsupportedHeaderNames.trim().isEmpty();
    }

    public static boolean shouldRetrySoftwareDecoder(boolean alreadyRetried,
                                                       String playbackUrl,
                                                       String unsupportedHeaderNames) {
        return !alreadyRetried
                && playbackUrl != null
                && !playbackUrl.trim().isEmpty()
                && canForwardRequestHeaders(unsupportedHeaderNames);
    }
}
