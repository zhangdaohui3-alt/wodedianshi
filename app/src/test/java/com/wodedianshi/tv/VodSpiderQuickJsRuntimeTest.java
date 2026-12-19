package com.wodedianshi.tv;


import org.json.JSONArray;
import org.junit.Test;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class VodSpiderQuickJsRuntimeTest {
    @Test public void rejectsAndClosesQuickJsStreamWhenSessionClosesBeforePublication() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("stream-data"));
            VodSpiderHttpClient.StreamResponse response = VodSpiderHttpClient.openStream(
                    server.url("/video").toString(), java.util.Collections.emptyMap(), null, 3000);
            java.util.Map<String, VodSpiderHttpClient.StreamResponse> active =
                    new java.util.concurrent.ConcurrentHashMap<>();

            assertFalse(VodSpiderQuickJsRuntime.publishProxyStream(
                    active, "late-token", response, () -> false));
            assertTrue(active.isEmpty());
            assertEquals(0, response.read(16).length);
        }
    }

    @Test public void publishesQuickJsStreamWhileSessionIsOpen() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("stream-data"));
            VodSpiderHttpClient.StreamResponse response = VodSpiderHttpClient.openStream(
                    server.url("/video").toString(), java.util.Collections.emptyMap(), null, 3000);
            java.util.Map<String, VodSpiderHttpClient.StreamResponse> active =
                    new java.util.concurrent.ConcurrentHashMap<>();

            assertTrue(VodSpiderQuickJsRuntime.publishProxyStream(
                    active, "live-token", response, () -> true));
            assertSame(response, active.get("live-token"));
            active.remove("live-token");
            response.close();
        }
    }

    @Test public void preservesTextPostBodyAsUtf8() throws Exception {
        assertArrayEquals("猫vod".getBytes(StandardCharsets.UTF_8),
                VodSpiderQuickJsRuntime.requestBodyBytes("猫vod"));
    }

    @Test public void convertsJsonByteArrayToExactBinaryBody() throws Exception {
        assertArrayEquals(new byte[]{0, 127, (byte)128, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(new JSONArray("[0,127,128,255]")));
    }

    @Test public void convertsJavaListAndBase64Body() throws Exception {
        assertArrayEquals(new byte[]{1, 2, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(Arrays.asList(1, 2, 255)));
        Map<String, Object> base64 = new HashMap<>();
        base64.put("base64", "AP8=");
        assertArrayEquals(new byte[]{0, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(base64));
    }

    @Test public void decodesBase64BodyWithWhitespace() throws Exception {
        Map<String, Object> base64 = new HashMap<>();
        base64.put("base64", "A P8= ");
        assertArrayEquals(new byte[]{0, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(base64));
    }

    @Test public void validatesCookieValuesAndHeaderNamesCaseInsensitively() {
        assertEquals("sid=abc; Path=/",VodSpiderQuickJsRuntime.validateCookieValue(" sid=abc; Path=/ "));
        assertTrue(VodSpiderQuickJsRuntime.hasHeader(
                java.util.Collections.singletonMap("cOoKiE","sid=abc"),"Cookie"));
        assertFalse(VodSpiderQuickJsRuntime.hasHeader(
                java.util.Collections.singletonMap("Referer","https://example.com"),"Cookie"));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.validateCookieValue("sid=abc\r\nInjected: yes"));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.validateCookieValue(" "));
    }

    @Test public void decodesQuickJsBinaryTransportPayloadAndOptionalPrefix() {
        assertArrayEquals(new byte[]{0, (byte) 255},
                VodSpiderQuickJsRuntime.decodeProxyBase64Body("AP8="));
        assertArrayEquals(new byte[]{0, (byte) 255},
                VodSpiderQuickJsRuntime.decodeProxyBase64Body("base64,AP8="));
    }

    @Test public void rejectsInvalidQuickJsBinaryTransportPayload() {
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.decodeProxyBase64Body("not-base64"));
    }

    @Test public void parsesQuickJsLiveDanmakuEventsAsJsonObjects() throws Exception {
        org.json.JSONObject item = VodSpiderQuickJsRuntime.parseDanmakuItem(
                "{\"text\":\"live message\",\"color\":6737151}");
        assertEquals("live message", item.getString("text"));
        assertEquals(6737151, item.getInt("color"));
    }

    @Test public void rejectsMalformedQuickJsLiveDanmakuEvents() {
        assertThrows(org.json.JSONException.class, () ->
                VodSpiderQuickJsRuntime.parseDanmakuItem("not-json"));
        assertThrows(org.json.JSONException.class, () ->
                VodSpiderQuickJsRuntime.parseDanmakuItem(" "));
    }

    @Test public void rejectsInvalidBinaryValuesAndOversizedBodies() {
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.requestBodyBytes(new JSONArray("[0,256]")));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.requestBodyBytes(new JSONArray("[1,1.5]")));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.requestBodyBytes(new byte[4 * 1024 * 1024 + 1]));
    }

    @Test public void publishAndCloseRaceDoesNotLeakQuickJsStream() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("stream-data"));
            VodSpiderHttpClient.StreamResponse response = VodSpiderHttpClient.openStream(
                    server.url("/video").toString(), java.util.Collections.emptyMap(), null, 3000);
            java.util.Map<String, VodSpiderHttpClient.StreamResponse> active =
                    new java.util.concurrent.ConcurrentHashMap<>();
            AtomicBoolean sessionOpen = new AtomicBoolean(true);
            CountDownLatch publisherEntered = new CountDownLatch(1);
            CountDownLatch allowPublisherToFinish = new CountDownLatch(1);
            CountDownLatch closeStarted = new CountDownLatch(1);
            AtomicBoolean published = new AtomicBoolean(true);

            Thread publisher = new Thread(() -> published.set(
                    VodSpiderQuickJsRuntime.publishProxyStream(active, "racing-token", response, () -> {
                        publisherEntered.countDown();
                        try {
                            if (!allowPublisherToFinish.await(2, TimeUnit.SECONDS))
                                throw new AssertionError("publisher was not released");
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(interrupted);
                        }
                        return sessionOpen.get();
                    })));
            publisher.start();
            assertTrue(publisherEntered.await(2, TimeUnit.SECONDS));

            Thread closer = new Thread(() -> {
                sessionOpen.set(false);
                closeStarted.countDown();
                synchronized (active) {
                    for (VodSpiderHttpClient.StreamResponse stream :
                            new java.util.ArrayList<>(active.values())) stream.close();
                    active.clear();
                }
            });
            closer.start();
            assertTrue("closer must mark the session closed before publication resumes",
                    closeStarted.await(2, TimeUnit.SECONDS));
            allowPublisherToFinish.countDown();
            publisher.join(2000);
            closer.join(2000);

            assertFalse("publisher must observe the closing session", published.get());
            assertTrue("no stream token may survive session close", active.isEmpty());
            assertEquals(0, response.read(16).length);
        }
    }

}
