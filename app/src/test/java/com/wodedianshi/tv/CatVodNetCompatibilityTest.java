package com.wodedianshi.tv;

import com.github.catvod.net.Net;
import com.github.catvod.net.NetOptions;

import fi.iki.elonen.NanoHTTPD;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

public class CatVodNetCompatibilityTest {
    @Test public void spiderNetExposesAUsableUserAgent() throws Exception {
        try (Net net = new Net(null, "user-agent-test")) {
            assertTrue(net.getUserAgent() != null && !net.getUserAgent().trim().isEmpty());
        }
    }

    @Test public void downloadLimitsDefaultToUnboundedAndRejectInvalidByteCounts() throws Exception {
        org.json.JSONObject defaults = new org.json.JSONObject();
        assertEquals(Long.MAX_VALUE,
                VodSpiderQuickJsNetBridge.positiveLongOption(defaults, "maxBytes", Long.MAX_VALUE));
        assertEquals(0L, VodSpiderQuickJsNetBridge.positiveLongOption(defaults, "size", 0L));

        org.json.JSONObject valid = new org.json.JSONObject("{\"maxBytes\":1048576,\"size\":4096}");
        assertEquals(1048576L,
                VodSpiderQuickJsNetBridge.positiveLongOption(valid, "maxBytes", Long.MAX_VALUE));
        assertEquals(4096L,
                VodSpiderQuickJsNetBridge.positiveLongOption(valid, "size", 0L));

        org.json.JSONObject fractional = new org.json.JSONObject("{\"size\":1.5}");
        assertThrows(IllegalArgumentException.class,
                () -> VodSpiderQuickJsNetBridge.positiveLongOption(fractional, "size", 0L));
        org.json.JSONObject zero = new org.json.JSONObject("{\"maxBytes\":0}");
        assertThrows(IllegalArgumentException.class,
                () -> VodSpiderQuickJsNetBridge.positiveLongOption(zero, "maxBytes", Long.MAX_VALUE));
        org.json.JSONObject text = new org.json.JSONObject("{\"size\":\"1024\"}");
        assertThrows(IllegalArgumentException.class,
                () -> VodSpiderQuickJsNetBridge.positiveLongOption(text, "size", 0L));
    }

    @Test public void isolatedSessionCookieFollowsHostAndPathButNotRootNet() throws Exception {
        try (Net root = new Net(null, "session-cookie-test")) {
            Net session = root.session();
            String login = "https://media.example.test/login";
            String playback = "https://media.example.test/api/playback";
            assertTrue(session.setCookie(login, "sid=abc123; Path=/; HttpOnly; Secure"));
            assertEquals("sid=abc123", session.getCookie(playback));
            assertEquals("", root.getCookie(playback));
            session.close();
            assertThrows(IllegalStateException.class, () -> session.getCookie(playback));
        }
    }

    @Test public void streamsHttpRangeResponseWithStatusHeadersAndOwnedClose() throws Exception {
        NanoHTTPD server = new NanoHTTPD("127.0.0.1", 0) {
            @Override public Response serve(IHTTPSession session) {
                assertEquals("bytes=1-2", session.getHeaders().get("range"));
                Response response = newFixedLengthResponse(Response.Status.PARTIAL_CONTENT,
                        "video/mp4", new ByteArrayInputStream(new byte[]{2, 3}), 2);
                response.addHeader("Content-Range", "bytes 1-2/4");
                response.addHeader("Accept-Ranges", "bytes");
                return response;
            }
        };
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false);
        try (Net net = new Net(null, "net-test")) {
            NetOptions options = NetOptions.from("{\"headers\":{\"Range\":\"bytes=1-2\"}}");
            Net.StreamResult result = net.requestStreamAsync(
                    "http://127.0.0.1:" + server.getListeningPort() + "/media", options)
                    .get(5, TimeUnit.SECONDS);
            assertEquals(206, result.code);
            assertEquals("video/mp4", result.contentType);
            assertEquals("bytes 1-2/4", result.headers.get("Content-Range"));
            assertArrayEquals(new byte[]{2, 3}, result.readAllBytes());
            result.close();
        } finally {
            server.stop();
        }
    }
}
