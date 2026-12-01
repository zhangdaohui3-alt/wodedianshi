package com.wodedianshi.tv;

import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import org.junit.Test;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class VodSourceDefinitionParserTest {
    @Test public void importsConventionalTvBoxCmsSites() {
        String json = "{\"sites\":["
                + "{\"key\":\"alpha\",\"name\":\"资源站A\",\"type\":\"1\","
                + "\"api\":\"https://api.example/v1\",\"searchable\":1,"
                + "\"quickSearch\":true,\"filterable\":0,\"categories\":\"电影&电视剧\"}"
                + "]}";
        VodSourceDefinitionParser.Result result =
                VodSourceDefinitionParser.parseTvBoxConfig(json);
        assertTrue(result.error, result.isUsable());
        assertEquals(1, result.sources.size());
        VodSourceDefinitionParser.Source source = result.sources.get(0);
        assertEquals(VodSourceDefinitionParser.Kind.TVBOX_API, source.kind);
        assertEquals("资源站A", source.name);
        assertTrue(source.searchable);
        assertTrue(source.quickSearch);
        assertFalse(source.filterable);
        assertEquals("电影&电视剧", source.categories);
    }

    @Test public void rejectsExecutableSpiderTypesAndUnsafeSchemes() {
        String json = "{\"sites\":["
                + "{\"key\":\"jar\",\"name\":\"JAR站\",\"type\":\"3\",\"api\":\"https://a.example/api\"},"
                + "{\"key\":\"js\",\"name\":\"脚本站\",\"type\":\"1\",\"api\":\"javascript:alert(1)\"},"
                + "{\"key\":\"file\",\"name\":\"本地\",\"type\":\"1\",\"api\":\"file:///tmp/api\"}"
                + "]}";
        VodSourceDefinitionParser.Result result =
                VodSourceDefinitionParser.parseTvBoxConfig(json);
        assertTrue(result.sources.isEmpty());
        assertEquals(3, result.rejectedCount);
    }

    @Test public void ignoresCredentialsEmbeddedInRemoteEndpoint() {
        String json = "{\"sites\":[{\"key\":\"x\",\"name\":\"X\","
                + "\"api\":\"https://user:pass@example.com/api\"}]}";
        assertFalse(VodSourceDefinitionParser.parseTvBoxConfig(json).isUsable());
    }

    @Test public void deduplicatesSameSourceIdentity() {
        String site = "{\"key\":\"same\",\"name\":\"站点\",\"api\":\"https://a.example/api\"}";
        VodSourceDefinitionParser.Result result = VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[" + site + "," + site + "]}");
        assertEquals(1, result.sources.size());
        assertEquals(1, result.rejectedCount);
    }

    @Test public void capsSourceCountAndRejectsOversizedConfig() {
        StringBuilder json = new StringBuilder("{\"sites\":[");
        for (int i = 0; i < VodSourceDefinitionParser.MAX_SOURCES + 3; i++) {
            if (i > 0) json.append(',');
            json.append("{\"key\":\"k").append(i).append("\",\"name\":\"N")
                    .append(i).append("\",\"api\":\"https://a").append(i)
                    .append(".example/api\"}");
        }
        json.append("]}");
        VodSourceDefinitionParser.Result result =
                VodSourceDefinitionParser.parseTvBoxConfig(json.toString());
        assertEquals(VodSourceDefinitionParser.MAX_SOURCES, result.sources.size());
        assertEquals(3, result.rejectedCount);
        assertFalse(VodSourceDefinitionParser.parseTvBoxConfig(
                new String(new char[VodSourceDefinitionParser.MAX_INPUT_CHARS + 1])).isUsable());
    }

    @Test public void createsPrivateM3uSourceOnlyForValidHttpUrl() {
        VodSourceDefinitionParser.Result valid = VodSourceDefinitionParser.parseM3uUrl(
                "https://media.example/movies.m3u", "个人片单");
        assertTrue(valid.isUsable());
        assertEquals(VodSourceDefinitionParser.Kind.M3U_PLAYLIST, valid.sources.get(0).kind);
        assertFalse(VodSourceDefinitionParser.parseM3uUrl(
                "javascript:alert(1)", "bad").isUsable());
    }

    @Test public void handlesMalformedOrMissingConfig() {
        assertFalse(VodSourceDefinitionParser.parseTvBoxConfig("not json").isUsable());
        assertFalse(VodSourceDefinitionParser.parseTvBoxConfig("{}").isUsable());
        assertFalse(VodSourceDefinitionParser.parseTvBoxConfig(null).isUsable());
    }
}
