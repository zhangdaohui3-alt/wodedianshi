package com.wodedianshi.tv;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class VodSpiderProxyResponseTest {
    @Test public void parsesCatVodJavaProxyTupleAndHeaders() throws Exception {
        final boolean[] closed = {false};
        ByteArrayInputStream body = trackedBody(closed);
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-cache");
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(
                new Object[]{206, "video/mp2t", body, headers});

        assertEquals(206, response.getStatusCode());
        assertEquals("video/mp2t", response.getContentType());
        assertEquals("no-cache", response.getHeaders().get("Cache-Control"));
        assertEquals(1, response.getBody().read());
        response.close();
        assertTrue("proxy response must close its upstream stream", closed[0]);
    }

    @Test public void acceptsNullOptionalTupleHeaders() throws Exception {
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(
                new Object[]{200, "application/octet-stream",
                        new ByteArrayInputStream(new byte[0]), null});
        assertTrue(response.getHeaders().isEmpty());
        response.close();
    }

    @Test public void adaptsNanoHttpdResponseUsingPublicSingleHeaderAccessor() throws Exception {
        final boolean[] closed = {false};
        FakeNanoHttpResponse raw = new FakeNanoHttpResponse(trackedBody(closed));
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(raw);
        assertEquals(206, response.getStatusCode());
        assertEquals("video/mp4", response.getContentType());
        assertEquals("bytes 0-9/100", response.getHeaders().get("Content-Range"));
        assertEquals("bytes", response.getHeaders().get("Accept-Ranges"));
        assertEquals("10", response.getHeaders().get("Content-Length"));
        assertEquals("no-cache", response.getHeaders().get("Cache-Control"));
        assertEquals(1, response.getBody().read());
        response.close();
        assertTrue(closed[0]);
    }

    @Test public void acceptsNanoHttpdResponseWithoutHeaders() throws Exception {
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(
                new FakeNanoHttpResponse(new ByteArrayInputStream(new byte[0]),
                        Collections.emptyMap()));
        assertTrue(response.getHeaders().isEmpty());
        response.close();
    }

    @Test public void rejectsStringBodyBecauseJavaContractRequiresStream() {
        expectInvalid(new Object[]{200, "video/mp4", "https://example.invalid/video.mp4"});
    }

    @Test public void rejectsMalformedStatusAndHeaderTypes() {
        expectInvalid(new Object[]{"200", "video/mp4", new ByteArrayInputStream(new byte[0])});
        expectInvalid(new Object[]{99, "video/mp4", new ByteArrayInputStream(new byte[0])});
        expectInvalid(new Object[]{200, "video/mp4", new ByteArrayInputStream(new byte[0]), "bad"});
    }

    @Test public void closeIsIdempotentAndBodyCannotBeReused() throws Exception {
        final boolean[] closed = {false};
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(
                new Object[]{200, "video/mp4", trackedBody(closed)});
        response.close();
        response.close();
        assertTrue(closed[0]);
        try {
            response.getBody();
            fail("closed response must not expose its body");
        } catch (IllegalStateException expected) {
            assertTrue(closed[0]);
        }
    }

    private static ByteArrayInputStream trackedBody(final boolean[] closed) {
        return new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override public void close() throws IOException {
                closed[0] = true;
                super.close();
            }
        };
    }

    /** Mirrors NanoHTTPD.Response's public API: getHeader(String), not getHeaders(). */
    public static final class FakeNanoHttpResponse {
        private final InputStream body;
        private final Map<String, String> headers;
        FakeNanoHttpResponse(InputStream body) {
            this(body, defaultHeaders());
        }
        FakeNanoHttpResponse(InputStream body, Map<String, String> headers) {
            this.body = body;
            this.headers = headers;
        }
        private static Map<String, String> defaultHeaders() {
            Map<String, String> headers = new HashMap<>();
            headers.put("Content-Range", "bytes 0-9/100");
            headers.put("Accept-Ranges", "bytes");
            headers.put("Content-Length", "10");
            headers.put("Cache-Control", "no-cache");
            return headers;
        }
        public FakeStatus getStatus() { return FakeStatus.PARTIAL_CONTENT; }
        public String getMimeType() { return "video/mp4"; }
        public InputStream getData() { return body; }
        public String getHeader(String name) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name)) return entry.getValue();
            }
            return null;
        }
    }

    public enum FakeStatus {
        PARTIAL_CONTENT;
        public int getRequestStatus() { return 206; }
    }

    private static void expectInvalid(Object raw) {
        try {
            VodSpiderProxyResponse.from(raw);
            fail("malformed CatVod proxy response must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
