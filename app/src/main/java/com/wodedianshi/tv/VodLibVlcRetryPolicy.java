package com.wodedianshi.tv;

/**
 * Pure decision policy for the bounded LibVLC same-route software decoder retry.
 * Decoder changes cannot repair a request that LibVLC cannot authenticate.
 */
public final class VodLibVlcRetryPolicy {
    private VodLibVlcRetryPolicy() { }

    public static boolean shouldRetrySoftwareDecoder(boolean alreadyRetried,
                                                       String playbackUrl,
                                                       String unsupportedHeaderNames) {
        return !alreadyRetried
                && playbackUrl != null
                && !playbackUrl.trim().isEmpty()
                && (unsupportedHeaderNames == null || unsupportedHeaderNames.trim().isEmpty());
    }
}
