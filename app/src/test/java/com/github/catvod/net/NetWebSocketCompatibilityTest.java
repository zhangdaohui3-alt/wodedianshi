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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class NetWebSocketCompatibilityTest {

    @Test public void wsReturnsHandshakeAndFirstCompleteTextMessage() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket webSocket, okhttp3.Response response) {
                    webSocket.send("first-message");
                }
                @Override public void onClosing(WebSocket webSocket, int code, String reason) {
                    webSocket.close(code, reason);
                }
            }));
            server.start();

            String url = "ws://" + server.getHostName() + ":" + server.getPort() + "/socket";
            JSONObject result = new JSONObject(net.ws(url, "{\"timeout\":3000}"));

            assertEquals(101, result.getInt("code"));
            assertEquals("first-message", result.getString("content"));
            assertTrue(result.isNull("error"));
        }
    }

    @Test public void wsSendsInitialDataAndForwardsHeaders() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onMessage(WebSocket webSocket, String text) {
                    webSocket.send("echo:" + text);
                }
                @Override public void onClosing(WebSocket webSocket, int code, String reason) {
                    webSocket.close(code, reason);
                }
            }));
            server.start();

            String url = "ws://" + server.getHostName() + ":" + server.getPort() + "/socket";
            JSONObject options = new JSONObject();
            options.put("timeout", 3000);
            options.put("data", "subscribe");
            options.put("headers", new JSONObject().put("X-Spider-Test", "header-value"));
            JSONObject result = new JSONObject(net.ws(url, options.toString()));

            assertEquals(101, result.getInt("code"));
            assertEquals("echo:subscribe", result.getString("content"));
            assertEquals("header-value", server.takeRequest(3, TimeUnit.SECONDS).getHeader("X-Spider-Test"));
        }
    }

    @Test public void connectDeliversOpenAndBinaryOrTextMessageEvents() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket webSocket, okhttp3.Response response) {
                    webSocket.send(okio.ByteString.of(new byte[]{0, 127, (byte) 128, (byte) 255}));
                }
            }));
            server.start();

            CountDownLatch message = new CountDownLatch(1);
            AtomicReference<NetSocket.Event> received = new AtomicReference<>();
            String url = "ws://" + server.getHostName() + ":" + server.getPort() + "/socket";
            NetSocket socket = net.connect(url, "{\"timeout\":3000}",
                    (connection, event) -> {
                        if ("message".equals(event.type)) {
                            received.set(event);
                            message.countDown();
                        }
                    });

            assertTrue("WebSocket message should arrive", message.await(3, TimeUnit.SECONDS));
            NetSocket.Event event = received.get();
            assertNotNull(event);
            assertEquals("message", event.type);
            assertTrue(event.binary);
            assertEquals(4, ((byte[]) event.content).length);
            socket.cancel();
        }
    }
    @Test public void closeCompletesHandshakeBeforeOwnerIsReleased() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            CountDownLatch serverClosing = new CountDownLatch(1);
            CountDownLatch clientClosed = new CountDownLatch(1);
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onClosing(WebSocket webSocket, int code, String reason) {
                    serverClosing.countDown();
                    webSocket.close(code, reason);
                }
            }));
            server.start();

            String url = "ws://" + server.getHostName() + ":" + server.getPort() + "/socket";
            net.connect(url, "{\"timeout\":3000}", (connection, event) -> {
                if ("open".equals(event.type)) connection.close();
                if ("close".equals(event.type)) clientClosed.countDown();
            });

            assertTrue("server should receive the close frame", serverClosing.await(3, TimeUnit.SECONDS));
            assertTrue("client should finish the close handshake", clientClosed.await(3, TimeUnit.SECONDS));
        }
    }

    @Test public void wsPreservesRejectedHandshakeStatusAndHeaders() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(403)
                    .addHeader("X-Handshake-Denied", "policy"));
            server.start();

            String url = "ws://" + server.getHostName() + ":" + server.getPort() + "/socket";
            JSONObject result = new JSONObject(net.ws(url, "{\"timeout\":3000}"));

            assertEquals(403, result.getInt("code"));
            assertEquals("policy", result.getJSONObject("headers").getString("X-Handshake-Denied"));
            assertTrue(result.getString("error").contains("403"));
        }
    }

    @Test public void wsEncodesRepeatedParamsAndUpdatesSessionCookies() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            AtomicReference<String> cookie = new AtomicReference<>("session=before");
            Net.Cookies jar = new Net.Cookies() {
                @Override public String getCookie(String url) { return cookie.get(); }
                @Override public boolean setCookie(String url, String value) {
                    cookie.set(value);
                    return true;
                }
            };
            try (Net net = new Net(jar)) {
                server.enqueue(new MockResponse().addHeader("Set-Cookie", "session=after; Path=/")
                        .withWebSocketUpgrade(new WebSocketListener() {
                            @Override public void onOpen(WebSocket webSocket, okhttp3.Response response) {
                                webSocket.send("ack");
                            }
                            @Override public void onClosing(WebSocket webSocket, int code, String reason) {
                                webSocket.close(code, reason);
                            }
                        }));
                server.start();

                JSONObject options = new JSONObject();
                options.put("timeout", 3000);
                options.put("cookie", true);
                options.put("params", new JSONObject().put("id", new org.json.JSONArray().put("one").put("two")));
                String url = "ws://" + server.getHostName() + ":" + server.getPort() + "/socket";
                JSONObject result = new JSONObject(net.ws(url, options.toString()));
                okhttp3.mockwebserver.RecordedRequest request = server.takeRequest(3, TimeUnit.SECONDS);

                assertEquals(101, result.getInt("code"));
                assertEquals("/socket?id=one&id=two", request.getPath());
                assertEquals("session=before", request.getHeader("Cookie"));
                assertEquals("session=after; Path=/", cookie.get());
            }
        }
    }

}
