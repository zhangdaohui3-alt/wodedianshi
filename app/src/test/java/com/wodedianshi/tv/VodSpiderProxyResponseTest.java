package com.wodedianshi.tv;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class VodSpiderProxyResponseTest {
    @Test public void parsesCatVodJavaProxyTupleAndHeaders() throws Exception {
        final boolean[] closed = {false};
        ByteArrayInputStream body = new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override public void close() throws IOException {
                closed[0] = true;
                super.close();
            }
        };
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

    @Test public void acceptsOptionalHeaders() throws Exception {
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(
                new Object[]{200, "application/octet-stream", new ByteArrayInputStream(new byte[0])});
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
        InputStream body = new ByteArrayInputStream(new byte[0]) {
            @Override public void close() throws IOException { closed[0] = true; super.close(); }
        };
        VodSpiderProxyResponse response = VodSpiderProxyResponse.from(
                new Object[]{200, "video/mp4", body});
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

    private static void expectInvalid(Object raw) {
        try {
            VodSpiderProxyResponse.from(raw);
            fail("malformed CatVod proxy response must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
