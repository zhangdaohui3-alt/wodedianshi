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

    @Test public void nullMapsAndNullEntriesAreSafe() {
        assertTrue(VodRequestHeaders.merge(null, null).isEmpty());
        Map<String, String> values = new LinkedHashMap<>();
        values.put(null, "ignored");
        values.put(" ", "ignored");
        values.put("X-Test", null);
        values.put("X-Keep", "yes");
        assertEquals(1, VodRequestHeaders.merge(values, null).size());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void resultIsImmutable() {
        VodRequestHeaders.merge(null, null).put("X-Test", "no");
    }
}
