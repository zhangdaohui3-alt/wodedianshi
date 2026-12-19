package com.wodedianshi.tv;

import fi.iki.elonen.NanoHTTPD;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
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

    @Test public void acceptsListFormCatVodProxyTupleAndClosesStream() throws Exception {
        final boolean[] closed = {false};
        ByteArrayInputStream body = trackedBody(closed);
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Range", "bytes 10-19/100");
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(Arrays.asList(
                206, "video/mp4", body, headers));

        assertEquals(206, response.getStatusCode());
        assertEquals("video/mp4", response.getContentType());
        assertEquals("bytes 10-19/100", response.getHeaders().get("Content-Range"));
        assertEquals(1, response.getBody().read());
        response.close();
        assertTrue("List-form proxy tuple must transfer stream ownership", closed[0]);
    }

    @Test public void acceptsNullOptionalTupleHeaders() throws Exception {
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(
                new Object[]{200, "application/octet-stream",
                        new ByteArrayInputStream(new byte[0]), null});
        assertTrue(response.getHeaders().isEmpty());
        response.close();
    }

    @Test public void adaptsRealNanoHttpd231ResponseAndPreservesRangeHeaders() throws Exception {
        final boolean[] closed = {false};
        NanoHTTPD.Response raw = NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.PARTIAL_CONTENT,
                "video/mp4",
                trackedBody(closed),
                3L);
        raw.addHeader("Content-Range", "bytes 0-2/100");
        raw.addHeader("Accept-Ranges", "bytes");
        raw.addHeader("Content-Length", "3");
        raw.addHeader("Cache-Control", "no-cache");

        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(raw);
        assertEquals(206, response.getStatusCode());
        assertEquals("video/mp4", response.getContentType());
        assertEquals("bytes 0-2/100", response.getHeaders().get("Content-Range"));
        assertEquals("bytes", response.getHeaders().get("Accept-Ranges"));
        assertEquals("3", response.getHeaders().get("Content-Length"));
        assertEquals("no-cache", response.getHeaders().get("Cache-Control"));
        assertEquals(1, response.getBody().read());
        response.close();
        assertTrue("adapted NanoHTTPD stream must be closed by owner", closed[0]);
    }

    @Test public void adaptsRealNanoHttpdResponseWithoutOptionalHeaders() throws Exception {
        NanoHTTPD.Response raw = NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.OK, "video/mp4", "");
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(raw);
        assertEquals(200, response.getStatusCode());
        assertTrue(response.getHeaders().get("Content-Range") == null);
        response.close();
    }

    @Test public void rejectsNanoHttpdLikeResponseWithoutPublicHeaderAccessor() {
        expectInvalid(new HeaderlessNanoResponse());
    }

    @Test public void rejectsStringBodyBecauseJavaContractRequiresStream() {
        expectInvalid(new Object[]{200, "video/mp4", "https://example.invalid/video.mp4"});
    }

    @Test public void rejectsMalformedStatusAndHeaderTypes() {
        expectInvalid(new Object[]{"200", "video/mp4", new ByteArrayInputStream(new byte[0])});
        expectInvalid(new Object[]{99, "video/mp4", new ByteArrayInputStream(new byte[0])});
        expectInvalid(new Object[]{200, "video/mp4", new ByteArrayInputStream(new byte[0]), "bad"});
    }

    @Test public void malformedTupleHeadersCloseUntransferredBody() {
        final boolean[] closed = {false};
        Map<String, Object> invalidHeaders = new HashMap<>();
        invalidHeaders.put("Content-Range", 123);

        expectInvalid(new Object[]{200, "video/mp4", trackedBody(closed), invalidHeaders});
        assertTrue("failed tuple adaptation must close its untransferred body", closed[0]);
    }

    @Test public void nanoHeaderAdaptationFailureClosesUntransferredBody() {
        final boolean[] closed = {false};
        expectInvalid(new ThrowingHeaderNanoResponse(trackedBody(closed)));
        assertTrue("failed NanoHTTPD adaptation must close its untransferred body", closed[0]);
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

    public static final class HeaderlessNanoResponse {
        public NanoHTTPD.Response.Status getStatus() { return NanoHTTPD.Response.Status.OK; }
        public String getMimeType() { return "video/mp4"; }
        public ByteArrayInputStream getData() { return new ByteArrayInputStream(new byte[0]); }
    }

    public static final class ThrowingHeaderNanoResponse {
        private final java.io.InputStream body;
        ThrowingHeaderNanoResponse(java.io.InputStream body) { this.body = body; }
        public NanoHTTPD.Response.Status getStatus() { return NanoHTTPD.Response.Status.OK; }
        public String getMimeType() { return "video/mp4"; }
        public java.io.InputStream getData() { return body; }
        public String getHeader(String name) { throw new IllegalStateException("simulated header failure"); }
    }

    private static ByteArrayInputStream trackedBody(final boolean[] closed) {
        return new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override public void close() throws IOException {
                closed[0] = true;
                super.close();
            }
        };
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
