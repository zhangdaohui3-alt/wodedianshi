package com.wodedianshi.tv;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class VodRequestHeadersTest {
    @Test public void preservesNormalHeaders() {
        Map<String, String> input = new LinkedHashMap<>();
        input.put("Referer", "https://example.com/");
        input.put("Cookie", "sid=abc");
        Map<String, String> safe = VodRequestHeaders.sanitize(input);
        assertEquals("https://example.com/", VodRequestHeaders.find(safe, "referer"));
        assertEquals("sid=abc", VodRequestHeaders.find(safe, "COOKIE"));
    }

    @Test public void rejectsHeaderInjection() {
        Map<String, String> input = new LinkedHashMap<>();
        input.put("Referer", "https://example.com/\r\nX-Evil: yes");
        input.put("Bad Name", "value");
        Map<String, String> safe = VodRequestHeaders.sanitize(input);
        assertTrue(safe.isEmpty());
    }

    @Test public void boundsHeaderValuesAndCount() {
        Map<String, String> input = new LinkedHashMap<>();
        input.put("X-Large", new String(new char[9000]).replace('\0', 'x'));
        Map<String, String> safe = VodRequestHeaders.sanitize(input);
        assertTrue(safe.isEmpty());
    }
}
