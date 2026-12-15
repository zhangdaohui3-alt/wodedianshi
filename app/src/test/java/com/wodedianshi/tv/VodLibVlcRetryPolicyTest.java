package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodLibVlcRetryPolicyTest {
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
}
