package com.github.catvod.net;

import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.json.JSONObject;
import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class NetAsyncCompatibilityTest {
    @Test public void requestAsyncReturnsBodyAndResponseHeaders() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(206)
                    .addHeader("X-Source", "vod").setBody("async-body"));
            server.start();
            Net.Result result = net.requestAsync(server.url("/vod").toString(), NetOptions.defaults())
                    .get(3, TimeUnit.SECONDS);
            assertEquals(206, result.code);
            assertEquals("vod", result.headers.get("X-Source"));
            assertEquals("async-body", result.text());
        }
    }

    @Test public void socketAsyncReturnsFirstMessage() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket socket, okhttp3.Response response) {
                    socket.send("async-ws");
                }
                @Override public void onClosing(WebSocket socket, int code, String reason) {
                    socket.close(code, reason);
                }
            }));
            server.start();
            Net.Result result = net.socketAsync("ws://" + server.getHostName() + ":"
                    + server.getPort() + "/socket", NetOptions.from("{\"timeout\":3000}"))
                    .get(4, TimeUnit.SECONDS);
            assertEquals(101, result.code);
            assertEquals("async-ws", result.text());
        }
    }

    @Test public void webSocketCallbackReceivesCompletion() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket socket, okhttp3.Response response) {
                    socket.send("callback-ws");
                }
                @Override public void onClosing(WebSocket socket, int code, String reason) {
                    socket.close(code, reason);
                }
            }));
            server.start();
            CountDownLatch completed = new CountDownLatch(1);
            AtomicReference<Net.Result> received = new AtomicReference<>();
            net.webSocket("ws://" + server.getHostName() + ":" + server.getPort() + "/socket",
                    NetOptions.from("{\"timeout\":3000}"), result -> {
                        received.set(result); completed.countDown();
                    });
            assertTrue(completed.await(4, TimeUnit.SECONDS));
            assertNotNull(received.get());
            assertEquals(101, received.get().code);
            assertEquals("callback-ws", received.get().text());
        }
    }
}
