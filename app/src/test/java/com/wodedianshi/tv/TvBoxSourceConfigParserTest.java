package com.wodedianshi.tv;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class TvBoxSourceConfigParserTest {
    @Test public void importsHttpCmsSourcesAndCapabilities() {
        String json = "{\"sites\":["
                + "{\"key\":\"film1\",\"name\":\"影视一站\","
                + "\"type\":0,\"api\":\"https://api.example/vod\","
                + "\"searchable\":true,\"quickSearch\":false,"
                + "\"filterable\":true,\"ext\":\"token\"}]}";

        TvBoxSourceConfigParser.Result result = TvBoxSourceConfigParser.parse(json);
        assertEquals(1, result.sources.size());
        TvBoxSourceConfigParser.Source source = result.sources.get(0);
        assertEquals("film1", source.key);
        assertEquals("影视一站", source.name);
        assertEquals("https://api.example/vod", source.api);
        assertEquals("token", source.ext);
        assertTrue(source.searchable);
        assertFalse(source.quickSearch);
        assertTrue(source.filterable);
        assertEquals(0, result.rejectedCount);
    }

    @Test public void rejectsExecutableAndNonHttpSources() {
        String json = "{\"sites\":["
                + "{\"key\":\"jar\",\"name\":\"脚本源\",\"type\":1,"
                + "\"api\":\"https://api.example/vod\",\"jar\":\"https://x/jar\"},"
                + "{\"key\":\"local\",\"name\":\"本地协议\",\"type\":0,"
                + "\"api\":\"file:///tmp/source\"},"
                + "{\"key\":\"script\",\"name\":\"脚本\",\"type\":0,"
                + "\"api\":\"javascript:alert(1)\"}]}";

        TvBoxSourceConfigParser.Result result = TvBoxSourceConfigParser.parse(json);
        assertTrue(result.sources.isEmpty());
        assertEquals(3, result.rejectedCount);
    }

    @Test public void rejectsDuplicateKeysAndMalformedRoot() {
        String duplicate = "{\"sites\":["
                + "{\"key\":\"same\",\"name\":\"A\",\"api\":\"https://a.example/vod\"},"
                + "{\"key\":\"same\",\"name\":\"B\",\"api\":\"https://b.example/vod\"}]}";
        TvBoxSourceConfigParser.Result result = TvBoxSourceConfigParser.parse(duplicate);
        assertEquals(1, result.sources.size());
        assertEquals(1, result.rejectedCount);

        try {
            TvBoxSourceConfigParser.parse("{not-json");
            fail("malformed JSON should be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("JSON"));
        }
    }

    @Test public void enforcesConfigurationSizeLimit() {
        StringBuilder oversized = new StringBuilder(TvBoxSourceConfigParser.MAX_CONFIG_CHARS + 1);
        while (oversized.length() <= TvBoxSourceConfigParser.MAX_CONFIG_CHARS) {
            oversized.append(' ');
        }
        try {
            TvBoxSourceConfigParser.parse(oversized.toString());
            fail("oversized configuration should be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("2 MB"));
        }
    }
}
