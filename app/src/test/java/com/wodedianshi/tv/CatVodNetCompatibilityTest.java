package com.wodedianshi.tv;

import com.github.catvod.net.Net;
import com.github.catvod.net.NetOptions;

import fi.iki.elonen.NanoHTTPD;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class CatVodNetCompatibilityTest {
    @Test public void cancellingPendingStreamDisconnectsTheInFlightHttpRequest() throws Exception {
        ServerSocket server = new ServerSocket(0);
        CountDownLatch requestReceived = new CountDownLatch(1);
        CountDownLatch clientDisconnected = new CountDownLatch(1);
        AtomicBoolean cleanDisconnect = new AtomicBoolean(false);
        Thread peer = new Thread(() -> {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(3000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), java.nio.charset.StandardCharsets.US_ASCII));
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) { }
                requestReceived.countDown();
                int value = socket.getInputStream().read();
                cleanDisconnect.set(value == -1);
            } catch (java.net.SocketTimeoutException timedOut) {
                cleanDisconnect.set(false);
            } catch (java.io.IOException disconnected) {
                // EOF or a reset is evidence that the client actively disconnected.
                cleanDisconnect.set(true);
            } catch (Exception unexpected) {
                cleanDisconnect.set(false);
            } finally {
                clientDisconnected.countDown();
            }
        }, "CatVod stream cancellation test peer");
        peer.setDaemon(true);
        peer.start();
        try (Net net = new Net(null, "net-cancel-test")) {
            java.util.concurrent.CompletableFuture<Net.StreamResult> pending =
                    net.requestStreamAsync("http://127.0.0.1:" + server.getLocalPort() + "/slow",
                            NetOptions.from("{\"timeout\":2000,\"callTimeout\":0}"));
            org.junit.Assert.assertTrue("request should reach the test server",
                    requestReceived.await(2, TimeUnit.SECONDS));
            assertEquals(true, pending.cancel(true));
            org.junit.Assert.assertTrue("cancellation should close the upstream socket",
                    clientDisconnected.await(2, TimeUnit.SECONDS));
            assertEquals(true, cleanDisconnect.get());
        } finally {
            server.close();
            peer.join(1000);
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
