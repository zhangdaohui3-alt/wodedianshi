package com.wodedianshi.tv;

import org.junit.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class VodRequestHeadersTest {
    @Test public void resolvedHeadersOverrideDefaultsWithoutCaseDuplicates() {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("Referer", "https://source.example/");
        defaults.put("User-Agent", "MyTV");
        defaults.put("Cookie", "old=1");

        Map<String, String> resolved = new LinkedHashMap<>();
        resolved.put("referer", "https://player.example/");
        resolved.put("cookie", "sid=2");

        Map<String, String> merged = VodRequestHeaders.merge(defaults, resolved);
        assertEquals(3, merged.size());
        assertEquals("https://player.example/", merged.get("referer"));
        assertEquals("sid=2", merged.get("cookie"));
        assertEquals("MyTV", merged.get("User-Agent"));
    }

    @Test public void detectsUserAgentHeaderCaseInsensitively() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("uSeR-aGeNt", "SpiderAgent/1.0");
        assertTrue(VodRequestHeaders.containsHeader(headers, "User-Agent"));
        assertFalse(VodRequestHeaders.containsHeader(headers, "Referer"));
        assertFalse(VodRequestHeaders.containsHeader(null, "User-Agent"));
    }

    @Test public void addsWebViewCookieOnlyWhenProviderDidNotSupplyOne() {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("Referer", "https://site.example/");
        Map<String, String> withCookie =
                VodRequestHeaders.withCookieIfAbsent(defaults, "sid=webview; token=abc");
        assertEquals("sid=webview; token=abc", withCookie.get("Cookie"));
        assertEquals("https://site.example/", withCookie.get("Referer"));

        Map<String, String> explicit = new LinkedHashMap<>();
        explicit.put("cookie", "sid=spider");
        Map<String, String> preserved =
                VodRequestHeaders.withCookieIfAbsent(explicit, "sid=webview");
        assertEquals(1, preserved.size());
        assertEquals("sid=spider", preserved.get("cookie"));
        assertSame(explicit, preserved);
        assertTrue(VodRequestHeaders.withCookieIfAbsent(null, "").isEmpty());
    }

    @Test public void nullMapsAndNullEntriesAreSafe() {
        assertTrue(VodRequestHeaders.merge(null, null).isEmpty());
        Map<String, String> values = new LinkedHashMap<>();
        values.put(null, "ignored");
        values.put(" ", "ignored");
        values.put("X-Test", null);
        values.put("X-Keep", "yes");
        assertEquals(1, VodRequestHeaders.merge(values, null).size());
    }

    @Test public void stripsHopByHopHeadersButKeepsOriginRequirements() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", "Spider/1.0");
        headers.put("Referer", "https://site.example/");
        headers.put("Cookie", "sid=secret");
        headers.put("Connection", "keep-alive, X-Connection-Only");
        headers.put("X-Connection-Only", "discard");
        headers.put("Keep-Alive", "timeout=5");
        headers.put("Range", "bytes=0-");

        Map<String, String> filtered = VodRequestHeaders.forLibVlc(headers);
        assertEquals(4, filtered.size());
        assertEquals("Spider/1.0", filtered.get("User-Agent"));
        assertEquals("https://site.example/", filtered.get("Referer"));
        assertEquals("sid=secret", filtered.get("Cookie"));
        assertEquals("bytes=0-", filtered.get("Range"));
        assertFalse(VodRequestHeaders.containsHeader(filtered, "Connection"));
        assertFalse(VodRequestHeaders.containsHeader(filtered, "X-Connection-Only"));
        assertFalse(VodRequestHeaders.containsHeader(filtered, "Keep-Alive"));
    }

    @Test public void nullOrEmptyHeadersRemainEmptyForLibVlc() {
        assertTrue(VodRequestHeaders.forLibVlc(null).isEmpty());
        assertTrue(VodRequestHeaders.forLibVlc(java.util.Collections.emptyMap()).isEmpty());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void resultIsImmutable() {
        VodRequestHeaders.merge(null, null).put("X-Test", "no");
    }
}
