package com.wodedianshi.tv;

import org.junit.Test;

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

    private static void assertRejected(String url) {
        try {
            VodSpiderHttpClient.validateHttpUrl(url);
            fail("URL should be rejected: " + url);
        } catch (IllegalArgumentException expected) { }
    }
}
