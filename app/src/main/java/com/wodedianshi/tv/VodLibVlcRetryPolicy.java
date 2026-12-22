package com.wodedianshi.tv;

/**
 * Pure decision policy for LibVLC VOD fallback and its bounded decoder retry.
 * Network/URL failures should move to another same-episode route; decoder failures
 * may still benefit from trying the alternate engine on the current route.
 */
public final class VodLibVlcRetryPolicy {
    private VodLibVlcRetryPolicy() { }

    public static boolean canForwardRequestHeaders(String unsupportedHeaderNames) {
        return unsupportedHeaderNames == null || unsupportedHeaderNames.trim().isEmpty();
    }

    /** HTTP responses that should exhaust alternate same-episode routes before an engine swap. */
    public static boolean shouldTryAlternateRouteBeforeEngineFallback(int httpStatus) {
        return httpStatus == 401 || httpStatus == 403 || httpStatus == 404 || httpStatus == 410
                || httpStatus == 408 || httpStatus == 425 || httpStatus == 429
                || (httpStatus >= 500 && httpStatus <= 599);
    }

    /**
     * Includes Media3 transport failures that have no HTTP response (DNS, connect and timeout).
     * Keep decoder/container errors out of this list so LibVLC can still rescue them.
     */
    public static boolean shouldTryAlternateRouteBeforeEngineFallback(
            int httpStatus, String playbackErrorCodeName) {
        if (shouldTryAlternateRouteBeforeEngineFallback(httpStatus)) return true;
        if (playbackErrorCodeName == null) return false;
        switch (playbackErrorCodeName) {
            case "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED":
            case "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT":
            case "ERROR_CODE_IO_BAD_HTTP_STATUS":
            case "ERROR_CODE_IO_FILE_NOT_FOUND":
                return true;
            default:
                return false;
        }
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
