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

    /** HTTP responses that should exhaust alternate same-episode routes before an engine swap. */
    public static boolean shouldTryAlternateRouteBeforeEngineFallback(int httpStatus) {
        return httpStatus == 401 || httpStatus == 403 || httpStatus == 404 || httpStatus == 410;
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
