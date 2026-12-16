package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderProtocolTest {
    @Test public void parsesTypeThreeJsSpiderSiteAndPreservesExt() throws Exception {
        VodSpiderSiteConfig site=VodSpiderSiteConfig.parse(
                "{\"type\":3,\"key\":\"drpy_demo\",\"name\":\"测试 JS Spider\","
                +"\"api\":\"./lib/drpy2.min.js\",\"ext\":\"./js/demo.js\","
                +"\"timeout\":45,\"searchable\":1,\"quickSearch\":0,"
                +"\"header\":{\"User-Agent\":\"MyTV\"}}");
        assertEquals("drpy_demo",site.key);
        assertEquals("./lib/drpy2.min.js",site.api);
        assertEquals("./js/demo.js",site.ext);
        assertEquals(30,site.timeoutSeconds);
        assertTrue(site.searchable);
        assertFalse(site.quickSearch);
        assertEquals("MyTV",site.headers.get("User-Agent"));
    }

    @Test public void parsesJarSpiderSiteWithoutLoadingIt() throws Exception {
        VodSpiderSiteConfig site=VodSpiderSiteConfig.parse(
                "{\"type\":3,\"key\":\"jar_demo\",\"name\":\"JAR\","
                +"\"api\":\"csp_Demo\",\"jar\":\"https://example.org/spider.jar\",\"ext\":\"{}\"}");
        assertEquals("csp_Demo",site.api);
        assertEquals("https://example.org/spider.jar",site.jar);
        assertEquals("{}",site.ext);
    }

    @Test public void rejectsNonSpiderTypeAndCredentialBearingRuntimeReferences() throws Exception {
        try {
            VodSpiderSiteConfig.parse("{\"type\":1,\"key\":\"cms\",\"name\":\"CMS\",\"api\":\"https://x.example/api\"}");
            fail("non type-3 site must not enter Spider runtime");
        } catch(IllegalArgumentException expected) { }
        try {
            VodSpiderSiteConfig.parse("{\"type\":3,\"key\":\"bad\",\"name\":\"bad\","
                    +"\"api\":\"https://user:pass@example.org/spider.js\"}");
            fail("credential-bearing reference must be rejected");
        } catch(IllegalArgumentException expected) { }
    }

    @Test public void parsesDirectPlayerResultWithHeaders() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://media.example/video.m3u8\","
                +"\"header\":{\"Referer\":\"https://site.example/\",\"User-Agent\":\"TVBox\"}}");
        assertEquals(VodSpiderProtocol.PlayKind.DIRECT,result.kind);
        assertEquals("https://media.example/video.m3u8",result.url);
        assertEquals("https://site.example/",result.headers.get("Referer"));
        assertEquals("TVBox",result.headers.get("User-Agent"));
    }

    @Test public void parserRequiredResponseIsNotMistakenForDirectMedia() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\"https://parser.example/?url=\","
                +"\"url\":\"https://vip.example/watch/123\"}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,result.kind);
        assertTrue(result.url.isEmpty());
        assertEquals("https://parser.example/?url=",result.parser);
    }

    @Test public void jxUrlAloneRequiresExternalParserEvenWhenParseFlagIsZero() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\\"parse\\":0,\\"jx\\":\\"https://parser.example/?url=\\","
                        + "\\"url\\":\\"https://vip.example/watch/123\\"}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,result.kind);
        assertTrue(result.url.isEmpty());
        assertEquals("https://parser.example/?url=",result.parser);
    }

    @Test public void rejectsMalformedAndNonHttpPlayerResults() throws Exception {
        assertEquals(VodSpiderProtocol.PlayKind.INVALID,
                VodSpiderProtocol.parsePlayerContent("{\"url\":\"file:///sdcard/video.mp4\"}").kind);
        assertEquals(VodSpiderProtocol.PlayKind.INVALID,
                VodSpiderProtocol.parsePlayerContent("not a player response").kind);
    }

    @Test public void detectsEpisodeGroupsInSpiderDetailResponse() {
        assertTrue(VodSpiderProtocol.hasEpisodeGroups(
                "{\"list\":[{\"vod_id\":\"1\",\"vod_play_from\":\"线路一\",\"vod_play_url\":\"第1集$abc\"}]}"));
        assertFalse(VodSpiderProtocol.hasEpisodeGroups("{\"list\":[{\"vod_id\":\"1\"}]}"));
    }
}
