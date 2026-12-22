package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderProtocolTest {
    @Test public void importsAndPersistsTopLevelTvBoxParsesForSpiderSites() throws Exception {
        String config="{\"spider\":\"https://cdn.example/spider.jar\",\"parses\":["
                +"{\"name\":\"解析A\",\"url\":\"https://parse-a.example/?url=\",\"type\":0},"
                +"{\"name\":\"解析B\",\"url\":\"https://parse-b.example/resolve/{url}\",\"type\":1}],"
                +"\"sites\":[{\"type\":3,\"key\":\"demo\",\"name\":\"Demo\",\"api\":\"csp_Demo\"}]}";
        java.util.List<VodSpiderSiteConfig> sites=VodSourceImportParser.parseSpiderSites(config);
        assertEquals(1,sites.size());
        assertEquals(2,sites.get(0).parsers.size());
        assertEquals("解析A",sites.get(0).parsers.get(0).name);
        assertEquals("https://parse-b.example/resolve/{url}",sites.get(0).parsers.get(1).url);
        org.json.JSONObject saved=sites.get(0).toJson(false);
        VodSpiderSiteConfig restored=VodSpiderSiteConfig.parse(saved);
        assertEquals(2,restored.parsers.size());
        assertEquals("https://parse-a.example/?url=",restored.parsers.get(0).url);
    }

    @Test public void parserTypeOneHonorsFlagAndPersistsParserHeaders() throws Exception {
        String config="{\"parses\":[{\"name\":\"JSON解析\",\"type\":1,\"url\":\"https://jx.example/api?url=\","
                +"\"ext\":{\"flag\":[\"qq\"],\"header\":{\"Referer\":\"https://source.example/\"}}}],"
                +"\"sites\":[{\"type\":3,\"key\":\"demo\",\"name\":\"Demo\",\"api\":\"csp_Demo\"}]}";
        VodSpiderSiteConfig site=VodSourceImportParser.parseSpiderSites(config).get(0);
        VodSpiderSiteConfig.ParserEndpoint parser=site.parsers.get(0);
        assertEquals(1,parser.type);
        assertEquals("https://source.example/",parser.headers.get("Referer"));
        assertEquals(java.util.Collections.singletonList("qq"),parser.flags);
        org.json.JSONObject stored=site.toJson(false);
        VodSpiderSiteConfig restored=VodSpiderSiteConfig.parse(stored);
        assertEquals("https://source.example/",restored.parsers.get(0).headers.get("Referer"));
        assertEquals(java.util.Collections.singletonList("qq"),restored.parsers.get(0).flags);
        VodSpiderProtocol.PlayResult qq=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"flag\":\"qq\",\"url\":\"https://vip.example/watch\"}");
        VodSpiderProtocol.PlayResult iqiyi=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"flag\":\"iqiyi\",\"url\":\"https://vip.example/watch\"}");
        assertEquals(1,VodSpiderParserResolver.selectCandidates(qq,restored.parsers).size());
        assertEquals(0,VodSpiderParserResolver.selectCandidates(iqiyi,restored.parsers).size());
    }

    @Test public void jxOneSelectsOrderedConfigParsersAndExplicitJxWins() throws Exception {
        VodSpiderProtocol.PlayResult fallback=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"url\":\"https://vip.example/watch\"}");
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured=java.util.Arrays.asList(
                new VodSpiderSiteConfig.ParserEndpoint("A","https://a.example/?url=",0),
                new VodSpiderSiteConfig.ParserEndpoint("B","https://b.example/?url=",1));
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> selected=
                VodSpiderParserResolver.selectCandidates(fallback,configured);
        assertEquals(2,selected.size());
        assertEquals("A",selected.get(0).name);
        assertEquals("B",selected.get(1).name);

        VodSpiderProtocol.PlayResult explicit=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\"https://direct.example/?url=\",\"url\":\"https://vip.example/watch\"}");
        selected=VodSpiderParserResolver.selectCandidates(explicit,configured);
        assertEquals(3,selected.size());
        assertEquals("Spider Web",selected.get(0).name);
        assertEquals("https://direct.example/?url=",selected.get(0).url);
        assertEquals("A",selected.get(1).name);
        assertEquals("B",selected.get(2).name);
    }

    @Test public void ignoresUnsafeTopLevelParserEntriesWithoutDroppingValidOnes() {
        String config="{\"parses\":[{\"name\":\"bad\",\"url\":\"file:///bad\"},"
                +"{\"name\":\"good\",\"url\":\"https://good.example/?url=\"}],"
                +"\"sites\":[{\"type\":3,\"key\":\"demo\",\"name\":\"Demo\",\"api\":\"csp_Demo\"}]}";
        java.util.List<VodSpiderSiteConfig> sites=VodSourceImportParser.parseSpiderSites(config);
        assertEquals(1,sites.size());
        assertEquals(1,sites.get(0).parsers.size());
        assertEquals("good",sites.get(0).parsers.get(0).name);
    }

    @Test public void parsesTypeThreeJsSpiderSiteAndPreservesExt() throws Exception {
        VodSpiderSiteConfig site=VodSpiderSiteConfig.parse(
                "{\"type\":3,\"key\":\"drpy_demo\",\"name\":\"测试 JS Spider\","
                +"\"api\":\"./lib/drpy2.min.js\",\"ext\":\"./js/demo.js\","
                +"\"timeout\":45,\"searchable\":1,\"quickSearch\":0,"
                +"\"header\":{\"User-Agent\":\"MyTV\"},\"click\":\"site-click-rule\"}");
        assertEquals("drpy_demo",site.key);
        assertEquals("./lib/drpy2.min.js",site.api);
        assertEquals("./js/demo.js",site.ext);
        assertEquals(30,site.timeoutSeconds);
        assertTrue(site.searchable);
        assertFalse(site.quickSearch);
        assertEquals("MyTV",site.headers.get("User-Agent"));
        assertEquals("site-click-rule",site.click);
        assertEquals("site-click-rule",VodSpiderSiteConfig.parse(site.toJson(true)).click);
    }

    @Test public void siteClickSurvivesDescriptorCopyHelpers() throws Exception {
        VodSpiderSiteConfig site=VodSpiderSiteConfig.parse(
                "{\"type\":3,\"key\":\"copy\",\"name\":\"Copy\","
                        + "\"api\":\"csp_Copy\",\"click\":\"click-rule\"}");
        assertEquals("click-rule",site.withName("Depot").click);
        assertEquals("click-rule",site.withJar("shared.jar").click);
        assertEquals("click-rule",site.withApi("csp_Copy2").click);
        assertEquals("click-rule",site.withParsers(java.util.Collections.emptyList()).click);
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
                "{\"parse\":0,\"jx\":\"https://parser.example/?url=\","
                        + "\"url\":\"https://vip.example/watch/123\"}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,result.kind);
        assertTrue(result.url.isEmpty());
        assertEquals("https://parser.example/?url=",result.parser);
    }

    @Test public void rawPlayUrlPrefixUsesTvBoxTypeZeroWebParser() throws Exception {
        org.json.JSONObject payload = new org.json.JSONObject()
                .put("playUrl", "https://parser.example/?url=")
                .put("url", "https://vip.example/watch/123");
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(payload.toString());
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,result.kind);
        assertEquals("https://parser.example/?url=",result.parser);
        assertEquals("https://vip.example/watch/123",result.qualities.get(0).url);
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

    @Test public void parsesCatVodMultiQualityContractAndKeepsSelectedQualityAndMetadata() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":{\"values\":["
                +"{\"n\":\"标清\",\"v\":\"https://cdn.example/480.m3u8\"},"
                +"{\"n\":\"4K\",\"v\":\"https://cdn.example/4k.m3u8\"}],\"position\":1},"
                +"\"header\":\"{\\\"Referer\\\":\\\"https://site.example/\\\",\\\"Cookie\\\":\\\"sid=1\\\"}\","
                +"\"position\":12500,\"format\":\"hls\",\"desc\":\"测试影片 第1集\"}");
        assertEquals(VodSpiderProtocol.PlayKind.DIRECT,result.kind);
        assertEquals("https://cdn.example/4k.m3u8",result.url);
        assertEquals(2,result.qualities.size());
        assertEquals("标清",result.qualities.get(0).name);
        assertEquals("4K",result.qualities.get(1).name);
        assertEquals(1,result.selectedQuality);
        assertEquals(12500L,result.startPositionMs);
        assertEquals("hls",result.format);
        assertEquals("测试影片 第1集",result.description);
        assertEquals("sid=1",result.headers.get("Cookie"));
        assertTrue(result.rawPayload.contains("\"url\""));
    }

    @Test public void parsesLegacyArrayQualityAndClampsInvalidSelectedIndex() throws Exception {
        VodSpiderProtocol.PlayResult tuple=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":[\"超清\",\"https://cdn.example/a.mp4\"]}");
        assertEquals("https://cdn.example/a.mp4",tuple.url);
        assertEquals("超清",tuple.qualities.get(0).name);

        VodSpiderProtocol.PlayResult object=VodSpiderProtocol.parsePlayerContent(
                "{\"url\":{\"values\":[{\"n\":\"A\",\"v\":\"https://cdn.example/a.mp4\"}],\"position\":99}}");
        assertEquals(0,object.selectedQuality);
        assertEquals("https://cdn.example/a.mp4",object.url);
    }

    @Test public void catVodPositionUsesOriginalValuesIndexWhenInvalidQualityEntriesAreSkipped() throws Exception {
        org.json.JSONObject root=new org.json.JSONObject();
        org.json.JSONObject url=new org.json.JSONObject();
        org.json.JSONArray values=new org.json.JSONArray();
        values.put(new org.json.JSONObject().put("n","无效线路").put("v","file:///not-media.mp4"));
        values.put(new org.json.JSONObject().put("n","标清").put("v","https://cdn.example/480.m3u8"));
        values.put(new org.json.JSONObject().put("n","4K").put("v","https://cdn.example/4k.m3u8"));
        url.put("values",values).put("position",2);
        root.put("url",url);
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(root.toString());
        assertEquals(2,result.qualities.size());
        assertEquals(1,result.selectedQuality);
        assertEquals("https://cdn.example/4k.m3u8",result.url);
    }

    @Test public void catVodQualityFallbackStartsAfterSelectedThenWrapsOnce() throws Exception {
        org.json.JSONObject root=new org.json.JSONObject();
        org.json.JSONObject url=new org.json.JSONObject();
        org.json.JSONArray values=new org.json.JSONArray();
        values.put(new org.json.JSONObject().put("n","480P").put("v","https://cdn.example/480.m3u8"));
        values.put(new org.json.JSONObject().put("n","720P").put("v","https://cdn.example/720.m3u8"));
        values.put(new org.json.JSONObject().put("n","4K").put("v","https://cdn.example/4k.m3u8"));
        url.put("values",values).put("position",1);
        root.put("url",url);
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(root.toString());
        assertEquals(java.util.Arrays.asList(2,0),
                VodSpiderProtocol.orderedQualityFallbackIndexes(
                        result.qualities,result.selectedQuality,result.url));
    }

    @Test public void parserRequiredPagesNeverBecomeDirectMediaFallbacks() throws Exception {
        org.json.JSONObject root=new org.json.JSONObject();
        org.json.JSONObject url=new org.json.JSONObject();
        org.json.JSONArray values=new org.json.JSONArray();
        values.put(new org.json.JSONObject().put("n","线路一").put("v","https://vip.example/watch"));
        values.put(new org.json.JSONObject().put("n","线路二").put("v","https://vip.example/watch2"));
        url.put("values",values).put("position",0);
        root.put("parse",1).put("jx","https://parser.example/?url=").put("url",url);
        VodSpiderProtocol.PlayResult parsed=VodSpiderProtocol.parsePlayerContent(root.toString());
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,parsed.kind);
        assertTrue(VodSpiderProtocol.directQualityFallbacks(parsed).isEmpty());

        org.json.JSONObject directRoot=new org.json.JSONObject();
        org.json.JSONObject directUrl=new org.json.JSONObject();
        org.json.JSONArray directValues=new org.json.JSONArray();
        directValues.put(new org.json.JSONObject().put("n","720P").put("v","https://cdn.example/720.m3u8"));
        directUrl.put("values",directValues);
        directRoot.put("url",directUrl);
        VodSpiderProtocol.PlayResult direct=VodSpiderProtocol.parsePlayerContent(directRoot.toString());
        assertEquals(1,VodSpiderProtocol.directQualityFallbacks(direct).size());
    }

    @Test public void preservesCatVodParserRequiredStateWithoutTreatingPageAsMedia() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\"https://parser.example/?url=\","
                +"\"url\":{\"values\":[{\"n\":\"原网页\",\"v\":\"https://vip.example/watch\"}]}}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,result.kind);
        assertEquals("https://parser.example/?url=",result.parser);
        assertTrue(result.url.isEmpty());
        assertEquals(1,result.qualities.size());
    }

    @Test public void sameUrlSpiderJarRevalidationIsThrottledButEventuallyRuns() {
        assertTrue(VodSpiderSessionManager.shouldRevalidateJar(null, 1000L));
        assertTrue(VodSpiderSessionManager.shouldRevalidateJar(0L, 1000L));
        assertFalse(VodSpiderSessionManager.shouldRevalidateJar(1000L, 1001L));
        assertTrue(VodSpiderSessionManager.shouldRevalidateJar(1000L, 901001L));
        assertTrue(VodSpiderSessionManager.shouldRevalidateJar(5000L, 4000L));
    }

    @Test public void runtimeFingerprintTracksExecutionConfigButNotDisplayMetadata() throws Exception {
        String prefix = "{\"type\":3,\"key\":\"demo\",\"api\":\"csp_Demo\",\"jar\":\"https://cdn.example/spider.jar\",";
        VodSpiderSiteConfig original = VodSpiderSiteConfig.parse(prefix
                +"\"name\":\"Demo\",\"ext\":\"{\\\"token\\\":1}\",\"timeout\":15,"
                +"\"header\":{\"User-Agent\":\"MyTV\",\"Referer\":\"https://site.example/\"}}");
        VodSpiderSiteConfig renamed = VodSpiderSiteConfig.parse(prefix
                +"\"name\":\"New display name\",\"ext\":\"{\\\"token\\\":1}\",\"timeout\":15,"
                +"\"header\":{\"Referer\":\"https://site.example/\",\"User-Agent\":\"MyTV\"}}");
        assertEquals(VodSpiderSessionManager.runtimeConfigFingerprint(original),
                VodSpiderSessionManager.runtimeConfigFingerprint(renamed));
        assertEquals(VodSpiderSessionManager.sourceId(original),
                VodSpiderSessionManager.sourceId(renamed));
        VodSpiderSiteConfig changedExt = VodSpiderSiteConfig.parse(prefix
                +"\"ext\":\"{\\\"token\\\":2}\",\"timeout\":15,\"header\":{\"User-Agent\":\"MyTV\"}}");
        VodSpiderSiteConfig changedHeaders = VodSpiderSiteConfig.parse(prefix
                +"\"ext\":\"{\\\"token\\\":1}\",\"timeout\":15,\"header\":{\"User-Agent\":\"OtherTV\"}}");
        VodSpiderSiteConfig changedTimeout = VodSpiderSiteConfig.parse(prefix
                +"\"ext\":\"{\\\"token\\\":1}\",\"timeout\":25,\"header\":{\"User-Agent\":\"MyTV\"}}");
        String baseline = VodSpiderSessionManager.runtimeConfigFingerprint(original);
        assertFalse(baseline.equals(VodSpiderSessionManager.runtimeConfigFingerprint(changedExt)));
        assertFalse(baseline.equals(VodSpiderSessionManager.runtimeConfigFingerprint(changedHeaders)));
        assertFalse(baseline.equals(VodSpiderSessionManager.runtimeConfigFingerprint(changedTimeout)));
        assertEquals(VodSpiderSessionManager.sourceId(original),
                VodSpiderSessionManager.sourceId(changedExt));
    }

    @Test public void retainsUpTo128CatVodQualityCandidatesAndSelectedIndex() throws Exception {
        StringBuilder values = new StringBuilder("{\"parse\":0,\"url\":{\"values\":[");
        for (int i = 0; i < 140; i++) {
            if (i > 0) values.append(',');
            values.append("{\"n\":\"线路").append(i)
                    .append("\",\"v\":\"https://cdn.example/").append(i).append(".m3u8\"}");
        }
        values.append("],\"position\":127}}");
        VodSpiderProtocol.PlayResult result =
                VodSpiderProtocol.parsePlayerContent(values.toString());
        assertEquals(128, result.qualities.size());
        assertEquals(127, result.selectedQuality);
        assertEquals("线路127", result.qualities.get(127).name);
        assertEquals("https://cdn.example/127.m3u8", result.url);
    }

    @Test public void supportsTvBoxJsonPlayUrlDirective() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\"url\":\"https://vip.example/watch\","
                + "\"playUrl\":\"json:https://json-jx.example/api?url=\"}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,result.kind);
        assertEquals("json:https://json-jx.example/api?url=",result.parser);
        assertEquals(1,result.qualities.size());
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> candidates=
                VodSpiderParserResolver.selectCandidates(result,java.util.Collections.emptyList());
        assertEquals(1,candidates.size());
        assertEquals("https://json-jx.example/api?url=",candidates.get(0).url);
    }

    @Test public void supportsTvBoxNamedParsePlayUrlDirectiveAndFallback() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\"url\":\"https://vip.example/watch\","
                + "\"playUrl\":\"parse:指定解析器\",\"flag\":\"qq\"}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER,result.kind);
        assertEquals("parse:指定解析器",result.parser);
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured=java.util.Arrays.asList(
                new VodSpiderSiteConfig.ParserEndpoint("备用A","https://a.example/?url=",1),
                new VodSpiderSiteConfig.ParserEndpoint("指定解析器","https://named.example/?url=",1,
                        java.util.Collections.singletonList("qq"),java.util.Collections.emptyMap()),
                new VodSpiderSiteConfig.ParserEndpoint("备用B","https://b.example/?url=",1));
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> candidates=
                VodSpiderParserResolver.selectCandidates(result,configured);
        assertEquals(3,candidates.size());
        assertEquals("指定解析器",candidates.get(0).name);
        assertEquals("https://named.example/?url=",candidates.get(0).url);
        assertEquals("备用A",candidates.get(1).name);
        assertEquals("备用B",candidates.get(2).name);
    }

    @Test public void unknownNamedParserFallsBackOnlyToCompatibleHttpParsers() throws Exception {
        VodSpiderProtocol.PlayResult result=VodSpiderProtocol.parsePlayerContent(
                "{\"url\":\"https://vip.example/watch\","
                + "\"playUrl\":\"parse:不存在\",\"flag\":\"qq\"}");
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured=java.util.Arrays.asList(
                new VodSpiderSiteConfig.ParserEndpoint("Web嗅探","https://sniff.example/",0),
                new VodSpiderSiteConfig.ParserEndpoint("JSON备用","https://json.example/?url=",1),
                new VodSpiderSiteConfig.ParserEndpoint("JAR解析","https://jar.example/parser.jar",3));
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> candidates=
                VodSpiderParserResolver.selectCandidates(result,configured);
        assertEquals(1,candidates.size());
        assertEquals("JSON备用",candidates.get(0).name);
    }

}
