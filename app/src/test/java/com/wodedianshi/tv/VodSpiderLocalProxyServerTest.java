package com.wodedianshi.tv;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VodSpiderLocalProxyServerTest {
    @Test public void forwardsRangeAndStreamsPartialContentToLocalPlayer() throws Exception {
        final AtomicReference<String> forwardedRange = new AtomicReference<>();
        final AtomicReference<String> forwardedEpisode = new AtomicReference<>();
        final CountDownLatch closed = new CountDownLatch(1);
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(requestHeaders -> {
                forwardedRange.set(requestHeaders.get("range"));
                forwardedEpisode.set(requestHeaders.get("episode"));
                Map<String, String> responseHeaders = new HashMap<>();
                responseHeaders.put("Content-Range", "bytes 1-2/4");
                responseHeaders.put("Accept-Ranges", "bytes");
                responseHeaders.put("Content-Length", "2");
                return VodSpiderProxyResponse.from(new Object[]{
                        206, "video/mp4", trackedBody(new byte[]{2, 3}, closed), responseHeaders});
            });

            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl + "?episode=episode-7").openConnection();
            connection.setRequestProperty("Range", "bytes=1-2");
            assertEquals(206, connection.getResponseCode());
            assertEquals("bytes=1-2", forwardedRange.get());
            assertEquals("episode-7", forwardedEpisode.get());
            assertEquals("bytes 1-2/4", connection.getHeaderField("Content-Range"));
            assertEquals("bytes", connection.getHeaderField("Accept-Ranges"));
            assertArrayEquals(new byte[]{2, 3}, connection.getInputStream().readAllBytes());
            connection.disconnect();
            assertTrue("upstream stream must close after downstream consumption", closed.await(2, TimeUnit.SECONDS));
        }
    }

    @Test public void headPreservesGetRepresentationLengthWithoutBody() throws Exception {
        final CountDownLatch closed = new CountDownLatch(1);
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> {
                Map<String, String> responseHeaders = new HashMap<>();
                responseHeaders.put("Content-Length", "4");
                responseHeaders.put("Accept-Ranges", "bytes");
                return VodSpiderProxyResponse.from(new Object[]{
                        200, "video/mp4", trackedBody(new byte[]{1, 2, 3, 4}, closed), responseHeaders});
            });
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            connection.setRequestMethod("HEAD");
            assertEquals(200, connection.getResponseCode());
            assertEquals("4", connection.getHeaderField("Content-Length"));
            assertTrue("HEAD must close the unused upstream body", closed.await(2, TimeUnit.SECONDS));
            connection.disconnect();
        }
    }

    @Test public void rewritesRegisteredProxyUrlForCatVodLanMode() {
        String lanUrl = VodSpiderLocalProxyServer.toLanUrl(
                "http://127.0.0.1:43127/vod/abc123?token=x", "192.168.1.20");
        assertEquals("http://192.168.1.20:43127/vod/abc123?token=x", lanUrl);
    }

    @Test public void lanModeUrlActuallyServesPlaybackBytesOverNetworkInterface() throws Exception {
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> VodSpiderProxyResponse.from(
                    new Object[]{200, "video/mp4", new ByteArrayInputStream(new byte[]{7, 8, 9})}));
            String lanUrl = VodSpiderLocalProxyServer.toLanUrl(
                    localUrl, VodSpiderLocalProxyServer.getLanAddress());
            HttpURLConnection connection = (HttpURLConnection) new URL(lanUrl).openConnection();
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(3000);
            assertEquals(200, connection.getResponseCode());
            assertArrayEquals(new byte[]{7, 8, 9}, connection.getInputStream().readAllBytes());
            connection.disconnect();
        }
    }

    @Test public void rejectsInvalidRegisteredProxyUrlForLanMode() {
        try {
            VodSpiderLocalProxyServer.toLanUrl("file:///tmp/video", "192.168.1.20");
            org.junit.Assert.fail("non-HTTP proxy URL must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("invalid"));
        }
    }

    @Test public void sharedRuntimeProxyRegistrationPublishesAndRemovesSiteEndpoint() throws Exception {
        String siteKey = "quickjs-proxy-test";
        String localUrl = VodSpiderJavaRuntime.registerProxyEndpoint(siteKey, headers ->
                VodSpiderProxyResponse.from(new Object[]{200, "text/plain",
                        new ByteArrayInputStream("ok".getBytes(java.nio.charset.StandardCharsets.UTF_8))}));
        assertEquals(localUrl, VodSpiderJavaRuntime.getProxyBaseUrl(siteKey, true));
        VodSpiderJavaRuntime.unregisterProxyEndpoint(siteKey, localUrl);
        try {
            VodSpiderJavaRuntime.getProxyBaseUrl(siteKey, true);
            org.junit.Assert.fail("unregistered proxy endpoint must not remain addressable");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("not registered"));
        }
    }

    @Test public void expiredSessionReturnsNotFound() throws Exception {
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> VodSpiderProxyResponse.from(
                    new Object[]{200, "video/mp4", new ByteArrayInputStream(new byte[]{1})}));
            server.unregister(localUrl);
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            assertEquals(404, connection.getResponseCode());
            connection.disconnect();
        }
    }

    @Test public void forwardsValid502StatusNotPresentInNanoHttpdEnum() throws Exception {
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> VodSpiderProxyResponse.from(
                    new Object[]{502, "text/plain", new ByteArrayInputStream(new byte[]{1})}));
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            assertEquals(502, connection.getResponseCode());
            connection.disconnect();
        }
    }

    private static ByteArrayInputStream trackedBody(byte[] bytes, CountDownLatch closed) {
        return new ByteArrayInputStream(bytes) {
            @Override public void close() throws IOException {
                closed.countDown();
                super.close();
            }
        };
    }
}
