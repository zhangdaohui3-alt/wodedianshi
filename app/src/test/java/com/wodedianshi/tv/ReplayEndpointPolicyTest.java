package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayEndpointPolicyTest {
    @Test public void acceptsHttpAndHttpsEndpointsAndPreservesTokens() {
        ReplayEndpointPolicy.Result http = ReplayEndpointPolicy.validate(" http://media.example/live.m3u8?token=a%2Fb ");
        assertTrue(http.isAccepted());
        assertEquals("http://media.example/live.m3u8?token=a%2Fb", http.endpoint);
        assertTrue(ReplayEndpointPolicy.validate("https://media.example/replay?id=1").isAccepted());
    }

    @Test public void rejectsEmptyMalformedAndRelativeUrls() {
        assertEquals(ReplayEndpointPolicy.Status.EMPTY, ReplayEndpointPolicy.validate(null).status);
        assertEquals(ReplayEndpointPolicy.Status.EMPTY, ReplayEndpointPolicy.validate("  ").status);
        assertEquals(ReplayEndpointPolicy.Status.MALFORMED, ReplayEndpointPolicy.validate("https://bad host/a").status);
        assertEquals(ReplayEndpointPolicy.Status.UNSUPPORTED_SCHEME, ReplayEndpointPolicy.validate("/replay/123").status);
    }

    @Test public void rejectsUnsupportedSchemesAndMissingHost() {
        assertEquals(ReplayEndpointPolicy.Status.UNSUPPORTED_SCHEME,
                ReplayEndpointPolicy.validate("file:///tmp/stream").status);
        assertEquals(ReplayEndpointPolicy.Status.UNSUPPORTED_SCHEME,
                ReplayEndpointPolicy.validate("rtsp://media.example/stream").status);
        assertEquals(ReplayEndpointPolicy.Status.MISSING_HOST,
                ReplayEndpointPolicy.validate("https:///missing-host").status);
    }

    @Test public void rejectsEmbeddedCredentials() {
        assertEquals(ReplayEndpointPolicy.Status.CREDENTIALS_FORBIDDEN,
                ReplayEndpointPolicy.validate("https://user:password@media.example/stream").status);
    }

    @Test public void rejectsOverlongEndpoint() {
        StringBuilder value = new StringBuilder("https://media.example/");
        while (value.length() <= ReplayEndpointPolicy.MAX_ENDPOINT_LENGTH) value.append('x');
        assertEquals(ReplayEndpointPolicy.Status.TOO_LONG, ReplayEndpointPolicy.validate(value.toString()).status);
    }

    @Test public void failedValidationNeverReturnsTheRejectedInput() {
        ReplayEndpointPolicy.Result result = ReplayEndpointPolicy.validate("javascript:alert(1)");
        assertFalse(result.isAccepted());
        assertEquals("", result.endpoint);
    }
}
