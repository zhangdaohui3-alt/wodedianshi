package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class TVBoxConfigParserTest {
    @Test public void parsesAndNormalizesSupportedCmsSites() {
        String json = "{\"sites\":["
                + "{\"key\":\"cms-a\",\"name\":\"站点A\",\"type\":1,"
                + "\"api\":\"https://example.com/api.php/provide/vod\","
                + "\"searchable\":true,\"quickSearch\":true,\"filterable\":true},"
                + "{\"key\":\"cms-b\",\"name\":\"站点B\",\"type\":\"4\","
                + "\"api\":\"http://example.net/api\"}]}";
        TVBoxConfigParser.Config config = TVBoxConfigParser.parse(json);
        assertEquals(2, config.sites.size());
        assertEquals("cms-a", config.sites.get(0).key);
        assertEquals("1", config.sites.get(0).type);
        assertTrue(config.sites.get(0).searchable);
        assertTrue(config.sites.get(0).quickSearch);
        assertTrue(config.sites.get(0).filterable);
        assertEquals("MyTV-Test", config.sites.get(0).headers.get("User-Agent"));
        assertFalse(config.sites.get(0).headers.containsKey("X-Test"));
        assertEquals("cms-b", config.sites.get(1).key);
        assertFalse(config.sites.get(1).searchable);
    }

    @Test public void skipsSpiderUnknownMalformedAndDuplicateEntries() {
        String json = "{\"sites\":["
                + "{\"key\":\"spider\",\"name\":\"Spider\",\"type\":3,\"api\":\"https://a.example\"},"
                + "{\"key\":\"bad\",\"name\":\"Bad\",\"type\":1,\"api\":\"javascript:alert(1)\"},"
                + "{\"key\":\"dup\",\"name\":\"First\",\"type\":0,\"api\":\"https://first.example\"},"
                + "{\"key\":\"dup\",\"name\":\"Second\",\"type\":0,\"api\":\"https://second.example\"},"
                + "{\"key\":\"\",\"name\":\"No key\",\"type\":0,\"api\":\"https://valid.example\"}]}";
        TVBoxConfigParser.Config config = TVBoxConfigParser.parse(json);
        assertEquals(1, config.sites.size());
        assertEquals("First", config.sites.get(0).name);
    }

    @Test public void rejectsMissingSitesAndMalformedJson() {
        try {
            TVBoxConfigParser.parse("{\"lives\":[]}");
            fail("expected missing sites error");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("sites"));
        }
        try {
            TVBoxConfigParser.parse("{not-json");
            fail("expected malformed JSON error");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Malformed"));
        }
    }

    @Test public void configListIsImmutable() {
        TVBoxConfigParser.Config config = TVBoxConfigParser.parse("{\"sites\":[]}");
        try {
            config.sites.add(null);
            fail("expected immutable list");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }
}
