package com.wodedianshi.tv;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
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

    @Test public void downstreamSocketAbortClosesUpstreamResponseStream() throws Exception {
        final CountDownLatch upstreamClosed = new CountDownLatch(1);
        final long responseBytes = 64L * 1024L * 1024L;
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> {
                Map<String, String> responseHeaders = new HashMap<>();
                responseHeaders.put("Content-Length", Long.toString(responseBytes));
                InputStream generated = new InputStream() {
                    private long remaining = responseBytes;
                    @Override public int read() {
                        if (remaining <= 0) return -1;
                        remaining--;
                        return 0x5a;
                    }
                    @Override public int read(byte[] buffer, int offset, int length) {
                        if (remaining <= 0) return -1;
                        int count = (int) Math.min(Math.min((long) length, remaining), 16 * 1024L);
                        java.util.Arrays.fill(buffer, offset, offset + count, (byte) 0x5a);
                        remaining -= count;
                        try { Thread.sleep(2L); } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return -1;
                        }
                        return count;
                    }
                    @Override public void close() {
                        upstreamClosed.countDown();
                    }
                };
                return VodSpiderProxyResponse.from(new Object[]{200, "video/mp4", generated, responseHeaders});
            });

            URL endpoint = new URL(localUrl);
            try (Socket client = new Socket(endpoint.getHost(), endpoint.getPort())) {
                client.setReceiveBufferSize(1024);
                client.setSoTimeout(3000);
                client.getOutputStream().write(("GET " + endpoint.getFile()
                        + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().flush();

                InputStream input = client.getInputStream();
                ByteArrayOutputStream headers = new ByteArrayOutputStream();
                int matched = 0;
                while (matched < 4) {
                    int value = input.read();
                    assertTrue("proxy must return response headers", value >= 0);
                    headers.write(value);
                    if ((matched == 0 || matched == 2) && value == '\r') matched++;
                    else if ((matched == 1 || matched == 3) && value == '\n') matched++;
                    else matched = value == '\r' ? 1 : 0;
                }
                byte[] firstBodyBytes = new byte[1024];
                int received = input.read(firstBodyBytes);
                assertTrue("proxy must begin streaming the body", received > 0);

                // Abort with TCP RST rather than consuming the declared 64 MiB body.
                client.setSoLinger(true, 0);
            }

            assertTrue("downstream abort must close the upstream response stream",
                    upstreamClosed.await(5, TimeUnit.SECONDS));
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

    @Test public void unregisterClosesAnActiveUpstreamResponseStream() throws Exception {
        final CountDownLatch upstreamClosed = new CountDownLatch(1);
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> VodSpiderProxyResponse.from(
                    new Object[]{200, "video/mp4", openEndedBody(upstreamClosed)}));
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            assertEquals(200, connection.getResponseCode());
            assertTrue("player should begin consuming the active stream",
                    connection.getInputStream().read() >= 0);
            server.unregister(localUrl);
            assertTrue("unregistering a Spider session must close its active upstream stream",
                    upstreamClosed.await(2, TimeUnit.SECONDS));
            connection.disconnect();
        }
    }

    @Test public void closingProxyServerClosesEveryActiveUpstreamResponseStream() throws Exception {
        final CountDownLatch upstreamClosed = new CountDownLatch(1);
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> VodSpiderProxyResponse.from(
                    new Object[]{200, "video/mp4", openEndedBody(upstreamClosed)}));
            HttpURLConnection connection = (HttpURLConnection) new URL(localUrl).openConnection();
            assertEquals(200, connection.getResponseCode());
            assertTrue("player should begin consuming the active stream",
                    connection.getInputStream().read() >= 0);
            server.close();
            assertTrue("closing the proxy server must close active upstream streams",
                    upstreamClosed.await(2, TimeUnit.SECONDS));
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

    private static InputStream openEndedBody(CountDownLatch closed) {
        return new InputStream() {
            private volatile boolean ended;
            @Override public int read() {
                return ended ? -1 : 0x5a;
            }
            @Override public int read(byte[] buffer, int offset, int length) {
                if (length == 0) return 0;
                if (ended) return -1;
                java.util.Arrays.fill(buffer, offset, offset + length, (byte) 0x5a);
                return length;
            }
            @Override public void close() {
                ended = true;
                closed.countDown();
            }
        };
    }

    private static ByteArrayInputStream trackedBody(byte[] bytes, CountDownLatch closed) {
        return new ByteArrayInputStream(bytes) {
            @Override public void close() throws IOException {
                closed.countDown();
                super.close();
            }
        };
    }

    @Test public void defaultProxyRouteFallsBackWhenLatestSiteIsUnregistered() throws Exception {
        String firstKey = "proxy-default-first-test";
        String secondKey = "proxy-default-second-test";
        String firstUrl = VodSpiderJavaRuntime.registerProxyEndpoint(firstKey, headers ->
                VodSpiderProxyResponse.from(new Object[]{200, "text/plain",
                        new ByteArrayInputStream("first".getBytes(StandardCharsets.UTF_8))}));
        String secondUrl = VodSpiderJavaRuntime.registerProxyEndpoint(secondKey, headers ->
                VodSpiderProxyResponse.from(new Object[]{200, "text/plain",
                        new ByteArrayInputStream("second".getBytes(StandardCharsets.UTF_8))}));

        assertEquals(secondUrl, VodSpiderJavaRuntime.getDefaultProxyBaseUrl(true));
        VodSpiderJavaRuntime.unregisterProxyEndpoint(secondKey, secondUrl);
        assertEquals(firstUrl, VodSpiderJavaRuntime.getDefaultProxyBaseUrl(true));
        VodSpiderJavaRuntime.unregisterProxyEndpoint(firstKey, firstUrl);
    }

    @Test public void unregisteringOldEndpointCannotRemoveReplacementForSameSiteKey() throws Exception {
        String siteKey = "proxy-replacement-test";
        String oldUrl = VodSpiderJavaRuntime.registerProxyEndpoint(siteKey, headers ->
                VodSpiderProxyResponse.from(new Object[]{200, "text/plain",
                        new ByteArrayInputStream("old".getBytes(StandardCharsets.UTF_8))}));
        String newUrl = VodSpiderJavaRuntime.registerProxyEndpoint(siteKey, headers ->
                VodSpiderProxyResponse.from(new Object[]{200, "text/plain",
                        new ByteArrayInputStream("new".getBytes(StandardCharsets.UTF_8))}));

        VodSpiderJavaRuntime.unregisterProxyEndpoint(siteKey, oldUrl);
        assertEquals(newUrl, VodSpiderJavaRuntime.getProxyBaseUrl(siteKey, true));
        VodSpiderJavaRuntime.unregisterProxyEndpoint(siteKey, newUrl);
    }

    @Test public void asyncUnregisterRemovesRouteBeforePotentiallyBlockingStreamClose() throws Exception {
        final CountDownLatch closeEntered = new CountDownLatch(1);
        final CountDownLatch allowClose = new CountDownLatch(1);
        try (VodSpiderLocalProxyServer server = new VodSpiderLocalProxyServer()) {
            String localUrl = server.register(headers -> VodSpiderProxyResponse.from(
                    new Object[]{200, "video/mp4", new InputStream() {
                        @Override public int read() { return 1; }
                        @Override public void close() throws IOException {
                            closeEntered.countDown();
                            try {
                                if (!allowClose.await(2, TimeUnit.SECONDS))
                                    throw new IOException("test close release timed out");
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                throw new IOException("test close interrupted", interrupted);
                            }
                        }
                    }}));
            HttpURLConnection active = (HttpURLConnection) new URL(localUrl).openConnection();
            active.setReadTimeout(3000);
            assertEquals(200, active.getResponseCode());
            assertTrue(active.getInputStream().read() >= 0);

            long started = System.nanoTime();
            server.unregisterAsync(localUrl);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            assertTrue("route removal must not wait for upstream close", elapsedMs < 500L);
            assertTrue("upstream close should be handed to a worker",
                    closeEntered.await(2, TimeUnit.SECONDS));

            HttpURLConnection expired = (HttpURLConnection) new URL(localUrl).openConnection();
            expired.setConnectTimeout(1000);
            expired.setReadTimeout(1000);
            assertEquals(404, expired.getResponseCode());
            expired.disconnect();
            allowClose.countDown();
            active.disconnect();
        } finally {
            allowClose.countDown();
        }
    }
}
