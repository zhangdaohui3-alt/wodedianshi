package com.wodedianshi.tv;

import org.junit.Test;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class VodSpiderHttpClientTest {
    @Test public void acceptsCredentialFreeHttpAndHttpsUrls() {
        assertEquals("https", VodSpiderHttpClient.validateHttpUrl(
                "https://media.example/path?a=1").getScheme());
        assertEquals("http", VodSpiderHttpClient.validateHttpUrl(
                "http://media.example/api").getScheme());
    }

    @Test public void rejectsFileAndCredentialUrlsButAllowsExplicitLanSources() {
        assertRejected("file:///sdcard/video.mp4");
        assertRejected("https://user:pass@media.example/video");
        assertEquals("localhost",VodSpiderHttpClient.validateHttpUrl(
                "http://localhost/private").getHost());
        assertEquals("127.0.0.1",VodSpiderHttpClient.validateHttpUrl(
                "http://127.0.0.1/private").getHost());
        assertEquals("192.168.1.20",VodSpiderHttpClient.validateHttpUrl(
                "http://192.168.1.20/private").getHost());
    }

    @Test public void requestHeadersAreBoundedAndExplicit() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Referer", "https://site.example/");
        headers.put("Cookie", "session=explicit");
        assertEquals(2, VodSpiderHttpClient.validateHeaders(headers).size());
    }

    @Test public void rejectsTransportAndHopByHopHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Host", "attacker.example");
        try {
            VodSpiderHttpClient.validateHeaders(headers);
            fail("Host override must be rejected");
        } catch (IllegalArgumentException expected) { }

        headers.clear();
        headers.put("X-Test", "ok\r\nInjected: yes");
        try {
            VodSpiderHttpClient.validateHeaders(headers);
            fail("header injection must be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void keepsSpiderCredentialsForSameOriginModuleImports() throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer private");
        headers.put("Cookie", "session=private");
        headers.put("X-Api-Key", "private-key");
        headers.put("Referer", "https://spider.example/detail");
        Map<String, String> actual = VodSpiderHttpClient.headersForOrigin(
                "https://spider.example/modules/main.js",
                "https://spider.example/modules/lib.js", headers);
        assertEquals(headers, actual);
    }

    @Test public void stripsStandardAndCustomCredentialsForCrossOriginModules() throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer private");
        headers.put("Cookie", "session=private");
        headers.put("X-Auth-Token", "private-token");
        headers.put("X-Api-Key", "private-key");
        headers.put("X-Client-Secret", "private-secret");
        headers.put("X-Signature", "private-signature");
        headers.put("Referer", "https://spider.example/detail");
        headers.put("User-Agent", "MyTV-Test");
        Map<String, String> actual = VodSpiderHttpClient.headersForOrigin(
                "https://spider.example/modules/main.js",
                "https://cdn.example/shared.js", headers);
        assertEquals(2, actual.size());
        assertEquals("https://spider.example/detail", actual.get("Referer"));
        assertEquals("MyTV-Test", actual.get("User-Agent"));
        assertFalse(actual.containsKey("Authorization"));
        assertFalse(actual.containsKey("Cookie"));
        assertFalse(actual.containsKey("X-Auth-Token"));
        assertFalse(actual.containsKey("X-Api-Key"));
        assertFalse(actual.containsKey("X-Client-Secret"));
        assertFalse(actual.containsKey("X-Signature"));
    }

    @Test public void enforcesTimeoutAndResponseSizeBounds() throws Exception {
        try {
            VodSpiderHttpClient.get("https://media.example/", null, 30000,
                    VodSpiderHttpClient.DEFAULT_MAX_RESPONSE_BYTES);
            fail("oversized timeout must be rejected before network access");
        } catch (IllegalArgumentException expected) { }

        try {
            VodSpiderHttpClient.get("https://media.example/", null, 3000,
                    VodSpiderHttpClient.MAX_RESPONSE_BYTES + 1);
            fail("oversized response cap must be rejected before network access");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void streamingTransportAllowsLanTargetsAndStillValidatesTimeout() throws Exception {
        // Validation must permit configured LAN/loopback targets without opening
        // a real socket during this unit test.
        assertEquals("127.0.0.1",VodSpiderHttpClient.validateHttpUrl(
                "http://127.0.0.1/video").getHost());
        try {
            VodSpiderHttpClient.openStream("https://media.example/video", null, null, 30000);
            fail("stream timeout must be validated before opening a connection");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void streamingTransportAcceptsPlaybackHeadersIncludingRangeAndCookies() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Referer", "https://site.example/detail");
        headers.put("Cookie", "session=abc");
        headers.put("Range", "bytes=0-");
        assertEquals(3, VodSpiderHttpClient.validateHeaders(headers).size());
    }


    @Test public void streamResponseCloseCanRaceWithAnInFlightRead() throws Exception {
        java.net.ServerSocket server = new java.net.ServerSocket(0);
        java.util.concurrent.CountDownLatch sentFirstByte = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseServer = new java.util.concurrent.CountDownLatch(1);
        Thread serverThread = new Thread(() -> {
            try (java.net.Socket socket = server.accept()) {
                java.io.OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: 2\r\nConnection: keep-alive\r\n\r\n").getBytes("US-ASCII"));
                out.write(1);
                out.flush();
                sentFirstByte.countDown();
                releaseServer.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception ignored) { }
        }, "spider-stream-cancel-test-server");
        serverThread.setDaemon(true);
        serverThread.start();
        VodSpiderHttpClient.StreamResponse response = null;
        java.util.concurrent.ExecutorService reader = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            response = VodSpiderHttpClient.openStream(
                    "http://127.0.0.1:" + server.getLocalPort() + "/stream",
                    null, null, 5000);
            assertTrue(sentFirstByte.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, response.body().read());
            final VodSpiderHttpClient.StreamResponse active = response;
            java.util.concurrent.Future<Integer> blockedRead = reader.submit(() -> active.body().read());
            // Give the second read time to enter the socket read before cancelling.
            Thread.sleep(100);
            active.close();
            try {
                blockedRead.get(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException expected) {
                // Socket close may surface as EOF or IOException depending on the JDK.
            }
            assertTrue("blocked read must finish after stream close",
                    blockedRead.isDone());
        } finally {
            if (response != null) response.close();
            releaseServer.countDown();
            reader.shutdownNow();
            server.close();
        }
    }

    @Test public void requestHandleCancelsCallWaitingForResponseHeaders() throws Exception {
        MockWebServer server = new MockWebServer();
        server.enqueue(new MockResponse().setSocketPolicy(
                okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE));
        server.start();
        VodSpiderHttpClient.StreamRequestHandle handle =
                VodSpiderHttpClient.newStreamRequestHandle();
        java.util.concurrent.ExecutorService executor =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<VodSpiderHttpClient.StreamResponse> opening =
                    executor.submit(() -> VodSpiderHttpClient.openStreamFollowingRedirects(
                            server.url("/slow-headers").toString(), "GET",
                            null, null, null, 10000, handle));
            assertNotNull("request should reach server", server.takeRequest(
                    2, java.util.concurrent.TimeUnit.SECONDS));
            handle.cancel();
            try {
                opening.get(2, java.util.concurrent.TimeUnit.SECONDS);
                fail("cancelled open must not return a live response");
            } catch (java.util.concurrent.ExecutionException expected) {
                assertTrue(expected.getCause() instanceof java.io.IOException);
            }
            assertTrue("open must finish promptly after cancellation", opening.isDone());
        } finally {
            handle.cancel();
            executor.shutdownNow();
            server.shutdown();
        }
    }

    @Test public void cancellableStreamPreservesPostBodyAndPlaybackHeaders() throws Exception {
        MockWebServer server = new MockWebServer();
        server.enqueue(new MockResponse().setResponseCode(206)
                .addHeader("Content-Type", "video/mp4")
                .addHeader("Set-Cookie", "media_session=abc; Path=/; HttpOnly")
                .setBody("segment"));
        server.start();
        VodSpiderHttpClient.StreamResponse response = null;
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Range", "bytes=100-");
            headers.put("Referer", "https://site.example/watch");
            response = VodSpiderHttpClient.openStream(server.url("/segment").toString(),
                    "POST", headers, "token=abc".getBytes("UTF-8"), null, 5000);
            assertEquals(206, response.statusCode);
            assertEquals("video/mp4", response.contentType);
            assertEquals(1, response.setCookieHeaders.size());
            assertEquals("media_session=abc; Path=/; HttpOnly", response.setCookieHeaders.get(0));
            assertEquals("segment", new String(response.read(64), "UTF-8"));
            RecordedRequest request = server.takeRequest();
            assertEquals("POST", request.getMethod());
            assertEquals("token=abc", request.getBody().readUtf8());
            assertEquals("bytes=100-", request.getHeader("Range"));
            assertEquals("https://site.example/watch", request.getHeader("Referer"));
        } finally {
            if (response != null) response.close();
            server.shutdown();
        }
    }

    @Test public void cancellableStreamRedirectStripsCredentialsAcrossOrigins() throws Exception {
        // One loopback server is sufficient: changing localhost to 127.0.0.1
        // changes the HTTP origin while avoiding a second ephemeral listener.
        MockWebServer server = new MockWebServer();
        server.start();
        server.enqueue(new MockResponse().setResponseCode(302)
                .addHeader("Location", server.url("/media").newBuilder()
                        .host("127.0.0.1").build().toString()));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("media"));
        VodSpiderHttpClient.StreamResponse response = null;
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Authorization", "Bearer private");
            headers.put("Cookie", "session=private");
            headers.put("X-Api-Key", "private-key");
            headers.put("Referer", server.url("/detail").toString());
            response = VodSpiderHttpClient.openStreamFollowingRedirects(
                    server.url("/redirect").toString(), "GET", headers, null, null, 5000);
            assertEquals(200, response.statusCode);
            assertEquals("media", new String(response.read(64), "UTF-8"));
            RecordedRequest first = server.takeRequest();
            RecordedRequest second = server.takeRequest();
            assertEquals("Bearer private", first.getHeader("Authorization"));
            assertEquals("session=private", first.getHeader("Cookie"));
            assertNull(second.getHeader("Authorization"));
            assertNull(second.getHeader("Cookie"));
            assertNull(second.getHeader("X-Api-Key"));
        } finally {
            if (response != null) response.close();
            server.shutdown();
        }
    }

    @Test public void cancellableStreamRedirectForwardsScopedSetCookie() throws Exception {
        MockWebServer server = new MockWebServer();
        server.enqueue(new MockResponse().setResponseCode(302)
                .addHeader("Location", "/media/segment")
                .addHeader("Set-Cookie", "media_session=redirected; Path=/media; HttpOnly"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("segment"));
        server.start();
        VodSpiderHttpClient.StreamResponse response = null;
        try {
            response = VodSpiderHttpClient.openStreamFollowingRedirects(
                    server.url("/redirect").toString(), "GET", null, null, null, 5000);
            assertEquals(200, response.statusCode);
            assertEquals("segment", new String(response.read(64), "UTF-8"));
            assertEquals(1, response.cookieUpdateHeaders.size());
            assertEquals("media_session=redirected; Path=/media; HttpOnly",
                    response.cookieUpdateHeaders.get(0));
            assertEquals(server.url("/redirect").toString(), response.cookieUpdateUrls.get(0));
            RecordedRequest first = server.takeRequest();
            RecordedRequest second = server.takeRequest();
            assertNull(first.getHeader("Cookie"));
            assertEquals("media_session=redirected", second.getHeader("Cookie"));
        } finally {
            if (response != null) response.close();
            server.shutdown();
        }
    }

    @Test public void redirectCookiePathIsNotSentOutsideItsPath() throws Exception {
        MockWebServer server = new MockWebServer();
        server.enqueue(new MockResponse().setResponseCode(302)
                .addHeader("Location", "/other/segment")
                .addHeader("Set-Cookie", "media_session=private; Path=/media; HttpOnly"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("segment"));
        server.start();
        VodSpiderHttpClient.StreamResponse response = null;
        try {
            response = VodSpiderHttpClient.openStreamFollowingRedirects(
                    server.url("/redirect").toString(), "GET", null, null, null, 5000);
            assertEquals(200, response.statusCode);
            RecordedRequest first = server.takeRequest();
            RecordedRequest second = server.takeRequest();
            assertNull(first.getHeader("Cookie"));
            assertNull(second.getHeader("Cookie"));
        } finally {
            if (response != null) response.close();
            server.shutdown();
        }
    }

    private static void assertRejected(String url) {
        try {
            VodSpiderHttpClient.validateHttpUrl(url);
            fail("URL should be rejected: " + url);
        } catch (IllegalArgumentException expected) { }
    }
}
