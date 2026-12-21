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

    @Test public void sourceDefaultsReachEveryProxyRequestAndSpecificHeadersOverride() throws Exception {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("Cookie", "source-cookie=abc");
        defaults.put("Origin", "https://source.example");
        defaults.put("Referer", "https://source.example/home");
        final AtomicReference<Map<String, String>> segment = new AtomicReference<>();
        final AtomicReference<Map<String, String>> key = new AtomicReference<>();
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(defaults, request -> {
                Map<String, String> copy = new HashMap<>(request);
                if ("segment".equals(request.get("resource"))) segment.set(copy);
                if ("key".equals(request.get("resource"))) key.set(copy);
                return VodSpiderProxyResponse.from(new Object[]{
                        200, "application/octet-stream",
                        new ByteArrayInputStream(new byte[]{1, 2, 3})});
            });

            HttpURLConnection segmentRequest = (HttpURLConnection)
                    new URL(localUrl + "?resource=segment").openConnection();
            segmentRequest.setRequestProperty("Referer", "https://media.example/master.m3u8");
            assertEquals(200, segmentRequest.getResponseCode());
            segmentRequest.getInputStream().close();
            segmentRequest.disconnect();

            HttpURLConnection keyRequest = (HttpURLConnection)
                    new URL(localUrl + "?resource=key").openConnection();
            assertEquals(200, keyRequest.getResponseCode());
            keyRequest.getInputStream().close();
            keyRequest.disconnect();
        }

        assertEquals("source-cookie=abc", header(segment.get(), "cookie"));
        assertEquals("https://source.example", header(segment.get(), "origin"));
        assertEquals("https://media.example/master.m3u8", header(segment.get(), "referer"));
        assertEquals("source-cookie=abc", header(key.get(), "cookie"));
        assertEquals("https://source.example", header(key.get(), "origin"));
        assertEquals("https://source.example/home", header(key.get(), "referer"));
    }

    @Test public void forwardsProviderSpecificPlaybackHeadersButNotHopByHopHeaders() throws Exception {
        final AtomicReference<Map<String, String>> forwarded = new AtomicReference<>();
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(request -> {
                forwarded.set(new HashMap<>(request));
                return VodSpiderProxyResponse.from(new Object[]{
                        200, "video/mp4", new ByteArrayInputStream(new byte[]{4, 5})});
            });
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            connection.setRequestProperty("X-Playback-Token", "provider-token");
            connection.setRequestProperty("X-Device-ID", "tv-box-7");
            assertEquals(200, connection.getResponseCode());
            connection.getInputStream().close();
            connection.disconnect();
        }
        assertEquals("provider-token", header(forwarded.get(), "x-playback-token"));
        assertEquals("tv-box-7", header(forwarded.get(), "x-device-id"));
        assertEquals(null, header(forwarded.get(), "host"));
        assertEquals(null, header(forwarded.get(), "content-length"));
        assertEquals(null, header(forwarded.get(), "connection"));
    }

    private static String header(Map<String, String> headers, String name) {
        if (headers == null) return null;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (name.equalsIgnoreCase(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    @Test public void filtersHeadersNominatedByConnectionField() {
        Map<String, String> incoming = new HashMap<>();
        incoming.put("Connection", "keep-alive, X-Internal-Hop");
        incoming.put("X-Internal-Hop", "must-not-cross-proxy");
        incoming.put("X-Playback-Token", "provider-token");

        Map<String, String> forwarded = VodSpiderLocalProxyServer.copyRequestHeaders(incoming);

        assertEquals(null, header(forwarded, "connection"));
        assertEquals(null, header(forwarded, "x-internal-hop"));
        assertEquals("provider-token", header(forwarded, "x-playback-token"));
    }

    @Test public void filtersConnectionNominatedUpstreamResponseHeaders() throws Exception {
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(request -> {
                Map<String, String> headers = new HashMap<>();
                headers.put("Connection", "X-Internal-Hop");
                headers.put("X-Internal-Hop", "must-not-reach-player");
                headers.put("X-Playback-Info", "ok");
                return VodSpiderProxyResponse.from(new Object[]{
                        200, "video/mp4", new ByteArrayInputStream(new byte[]{1}), headers});
            });
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            assertEquals(200, connection.getResponseCode());
            assertEquals(null, connection.getHeaderField("X-Internal-Hop"));
            assertEquals("ok", connection.getHeaderField("X-Playback-Info"));
            connection.getInputStream().close();
            connection.disconnect();
        }
    }

    @Test public void preservesUpstreamRedirectLocationWithoutFollowingIt() throws Exception {
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String location = "https://media.example/redirected/master.m3u8";
            String localUrl = server.register(request -> {
                Map<String, String> headers = new HashMap<>();
                headers.put("Location", location);
                return VodSpiderProxyResponse.from(new Object[]{
                        302, "text/plain", new ByteArrayInputStream(new byte[0]), headers});
            });
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            connection.setInstanceFollowRedirects(false);
            assertEquals(302, connection.getResponseCode());
            assertEquals(location, connection.getHeaderField("Location"));
            connection.disconnect();
        }
    }

    @Test public void resolvesRelativeSpiderRedirectAgainstOriginalMediaUrl() throws Exception {
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(request -> {
                assertEquals("https://origin.example/videos/season/master.m3u8", request.get("url"));
                Map<String, String> headers = new HashMap<>();
                headers.put("Location", "../segments/segment-01.ts?token=abc");
                return VodSpiderProxyResponse.from(new Object[]{
                        302, "text/plain", new ByteArrayInputStream(new byte[0]), headers});
            });
            String encoded = java.net.URLEncoder.encode(
                    "https://origin.example/videos/season/master.m3u8", "UTF-8");
            HttpURLConnection connection = (HttpURLConnection)
                    new URL(localUrl + "?url=" + encoded).openConnection();
            connection.setInstanceFollowRedirects(false);
            assertEquals(302, connection.getResponseCode());
            assertEquals("https://origin.example/videos/segments/segment-01.ts?token=abc",
                    connection.getHeaderField("Location"));
            connection.disconnect();
        }
    }

    @Test public void leavesAbsoluteSpiderRedirectUnchanged() {
        assertEquals("https://cdn.example/video.m3u8",
                VodSpiderLocalProxyServer.resolveRedirectLocation(302,
                        "https://cdn.example/video.m3u8",
                        "https://origin.example/master.m3u8"));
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
