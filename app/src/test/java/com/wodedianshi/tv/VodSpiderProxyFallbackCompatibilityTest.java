package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Compatibility checks for CatVod's tuple and NanoHTTPD response shapes. */
public class VodSpiderProxyFallbackCompatibilityTest {
    public static final class FakeStatus {
        private final int code;
        FakeStatus(int code) { this.code = code; }
        public int getRequestStatus() { return code; }
    }

    public static final class FakeNanoResponse {
        private final FakeStatus status;
        FakeNanoResponse(int code) { status = new FakeStatus(code); }
        public FakeStatus getStatus() { return status; }
    }

    @Test public void recognizesTupleNotFoundResponse() {
        assertTrue(VodSpiderJavaRuntime.isProxyNotFound(
                new Object[]{404, "text/plain", ""}));
        assertFalse(VodSpiderJavaRuntime.isProxyNotFound(
                new Object[]{200, "video/mp4", ""}));
    }

    @Test public void recognizesNanoHttpResponseNotFoundAndAllowsStaticFallback() {
        assertTrue(VodSpiderJavaRuntime.isProxyNotFound(new FakeNanoResponse(404)));
        assertFalse(VodSpiderJavaRuntime.isProxyNotFound(new FakeNanoResponse(200)));
        assertFalse(VodSpiderJavaRuntime.isProxyNotFound(new FakeNanoResponse(502)));
    }
}
