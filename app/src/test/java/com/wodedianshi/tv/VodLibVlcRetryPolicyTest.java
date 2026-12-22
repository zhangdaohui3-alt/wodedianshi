package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodLibVlcRetryPolicyTest {
    @Test public void allowsLibVlcOnlyWhenAllRequiredHeadersCanBeForwarded() {
        assertTrue(VodLibVlcRetryPolicy.canForwardRequestHeaders(""));
        assertTrue(VodLibVlcRetryPolicy.canForwardRequestHeaders(null));
        assertFalse(VodLibVlcRetryPolicy.canForwardRequestHeaders("Cookie"));
        assertFalse(VodLibVlcRetryPolicy.canForwardRequestHeaders("Authorization,Origin"));
    }

    @Test public void triesAlternateEpisodeRouteBeforeEngineFallbackForDefinitiveHttpFailures() {
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(401));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(403));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(404));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(410));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(408));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(425));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(429));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(500));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(502));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(503));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(504));
        assertFalse(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(0));
        assertFalse(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(200));
        assertFalse(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(301));
        assertFalse(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(400));
    }

    @Test public void allowsOneRetryForHttpRouteWithSupportedHeaders() {
        assertTrue(VodLibVlcRetryPolicy.shouldRetrySoftwareDecoder(
                false, "https://media.example/movie.m3u8", ""));
    }

    @Test public void rejectsRetryWhenAnyRequiredHeaderIsUnsupported() {
        assertFalse(VodLibVlcRetryPolicy.shouldRetrySoftwareDecoder(
                false, "https://media.example/movie.m3u8", "Cookie,Origin"));
    }

    @Test public void rejectsRetryAfterTheSingleAttemptWasUsed() {
        assertFalse(VodLibVlcRetryPolicy.shouldRetrySoftwareDecoder(
                true, "https://media.example/movie.m3u8", ""));
    }

    @Test public void rejectsMissingOrBlankPlaybackUrl() {
        assertFalse(VodLibVlcRetryPolicy.shouldRetrySoftwareDecoder(false, null, ""));
        assertFalse(VodLibVlcRetryPolicy.shouldRetrySoftwareDecoder(false, "  ", ""));
    }

    @Test public void treatsNullHeaderDiagnosticAsNoUnsupportedHeaders() {
        assertTrue(VodLibVlcRetryPolicy.shouldRetrySoftwareDecoder(
                false, "https://media.example/movie.m3u8", null));
    }

    @Test public void networkTransportFailuresTryAnotherRouteBeforeChangingEngine() {
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(
                0, "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(
                0, "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT"));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(
                0, "ERROR_CODE_IO_BAD_HTTP_STATUS"));
        assertTrue(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(
                0, "ERROR_CODE_IO_FILE_NOT_FOUND"));
    }

    @Test public void decoderFailuresKeepSameRouteEngineFallbackAvailable() {
        assertFalse(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(
                0, "ERROR_CODE_DECODING_FAILED"));
        assertFalse(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(
                0, "ERROR_CODE_AUDIO_TRACK_INIT_FAILED"));
        assertFalse(VodLibVlcRetryPolicy.shouldTryAlternateRouteBeforeEngineFallback(200,
                "ERROR_CODE_DECODING_FAILED"));
    }
}
