package com.wodedianshi.tv;

import org.junit.Test;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class VodSpiderParserResolverTest {
    @Test public void appendsEncodedMediaUrlToCatVodJxTemplate() throws Exception {
        String result = VodSpiderParserResolver.buildRequestUrl(
                "https://parser.example/api?url=",
                "https://vip.example/watch?id=1&name=中文");
        assertEquals("https://parser.example/api?url=https%3A%2F%2Fvip.example%2Fwatch%3Fid%3D1%26name%3D%E4%B8%AD%E6%96%87", result);
    }

    @Test public void supportsUrlPlaceholderAndAddsMissingQueryParameter() throws Exception {
        assertEquals("https://parser.example/resolve/https%3A%2F%2Fvip.example%2Fwatch",
                VodSpiderParserResolver.buildRequestUrl(
                        "https://parser.example/resolve/{url}", "https://vip.example/watch"));
        assertEquals("https://parser.example/api?token=x&url=https%3A%2F%2Fvip.example%2Fwatch",
                VodSpiderParserResolver.buildRequestUrl(
                        "https://parser.example/api?token=x", "https://vip.example/watch"));
        assertEquals("https://parser.example/resolve?u=https%3A%2F%2Fvip.example%2Fwatch",
                VodSpiderParserResolver.buildRequestUrl(
                        "https://parser.example/resolve?u=%s", "https://vip.example/watch"));
    }

    @Test public void acceptsPlainTextAndJsonMediaResponses() throws Exception {
        VodSpiderParserResolver.Resolved plain = VodSpiderParserResolver.parseResponse(
                "https://media.example/video.m3u8");
        assertNotNull(plain);
        assertEquals("https://media.example/video.m3u8", plain.url);

        VodSpiderParserResolver.Resolved json = VodSpiderParserResolver.parseResponse(
                "{\"code\":0,\"data\":{\"url\":\"https://media.example/video.m3u8\","
                        + "\"header\":{\"Referer\":\"https://source.example/\"}}}");
        assertNotNull(json);
        assertEquals("https://media.example/video.m3u8", json.url);
        assertEquals("https://source.example/", json.headers.get("Referer"));
    }

    @Test public void resolvesExplicitJxEndpointOverLoopbackAndPreservesHeaders() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(200).setBody(
                    "{\"code\":0,\"data\":{\"url\":\"https://cdn.example/movie.m3u8\","
                            + "\"headers\":{\"Referer\":\"https://media.example/\"}}}"));
            server.start();
            java.util.Map<String,String> requestHeaders=Collections.singletonMap(
                    "User-Agent","MyTV-Test");
            VodSpiderParserResolver.Resolved result=VodSpiderParserResolver.resolveEndpoint(
                    server.url("/jx?url=").toString(),"https://page.example/watch?id=7",
                    requestHeaders,5);
            assertEquals("https://cdn.example/movie.m3u8",result.url);
            assertEquals("https://media.example/",result.headers.get("Referer"));
            assertEquals("MyTV-Test",result.headers.get("User-Agent"));
            RecordedRequest request=server.takeRequest();
            assertEquals("https://page.example/watch?id=7",
                    request.getRequestUrl().queryParameter("url"));
            assertEquals("MyTV-Test",request.getHeader("User-Agent"));
        }
    }

    @Test public void carriesSiteHeadersThroughExternalJxResolutionToMedia() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(200).setBody(
                    "{\"data\":{\"url\":\"https://cdn.example/movie.m3u8\","
                            + "\"headers\":{\"Referer\":\"https://cdn.example/\"}}}"));
            server.start();
            VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                    "{\"parse\":1,\"jx\":\"1\","
                            + "\"url\":\"https://page.example/watch\"}");
            java.util.Map<String,String> siteHeaders = new java.util.LinkedHashMap<>();
            siteHeaders.put("Cookie","sid=site-session");
            siteHeaders.put("Origin","https://site.example");
            siteHeaders.put("Referer","https://site.example/watch");
            VodSpiderParserResolver.Resolved result = VodSpiderParserResolver.resolve(
                    play,siteHeaders,5,Collections.singletonList(
                            new VodSpiderSiteConfig.ParserEndpoint("configured",
                                    server.url("/jx?url=").toString(),1)));
            assertEquals("https://cdn.example/movie.m3u8",result.url);
            assertEquals("sid=site-session",result.headers.get("Cookie"));
            assertEquals("https://site.example",result.headers.get("Origin"));
            assertEquals("https://cdn.example/",result.headers.get("Referer"));
        }
    }

    @Test public void explicitSpiderJxKeepsConfiguredHttpParsersAsFallbacks() throws Exception {
        VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\"https://spider.example/jx?url=\","
                        + "\"flag\":\"m3u8\",\"url\":\"https://vip.example/watch\"}");
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured = java.util.Arrays.asList(
                new VodSpiderSiteConfig.ParserEndpoint("wrong type", "https://ignore.example/?url=", 0),
                new VodSpiderSiteConfig.ParserEndpoint("wrong flag", "https://ignore-flag.example/?url=", 1,
                        Collections.singletonList("mp4"), Collections.emptyMap()),
                new VodSpiderSiteConfig.ParserEndpoint("fallback one", "https://fallback.example/one?url=", 1),
                new VodSpiderSiteConfig.ParserEndpoint("fallback two", "https://fallback.example/two?url=", 1));
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> selected =
                VodSpiderParserResolver.selectCandidates(play, configured);
        assertEquals(4, selected.size());
        assertEquals("Spider Web", selected.get(0).name);
        assertEquals(0, selected.get(0).type);
        assertEquals("wrong type", selected.get(1).name);
        assertEquals("fallback one", selected.get(2).name);
        assertEquals("fallback two", selected.get(3).name);
    }

    @Test public void failedSpiderJxFallsThroughToConfiguredHttpParser() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(503).setBody("temporarily unavailable"));
            server.enqueue(new MockResponse().setResponseCode(200).setBody(
                    "{\"code\":0,\"data\":{\"url\":\"https://cdn.example/fallback.m3u8\"}}"));
            server.start();

            String base = server.url("/").toString();
            VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                    "{\"parse\":1,\"jx\":\"json:"+base+"jx?url=\","
                            + "\"flag\":\"m3u8\",\"url\":\"https://vip.example/watch\"}");
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured = Collections.singletonList(
                    new VodSpiderSiteConfig.ParserEndpoint("configured fallback",base+"fallback?url=",1));

            VodSpiderParserResolver.Resolved result = VodSpiderParserResolver.resolve(
                    play,Collections.emptyMap(),5,configured);

            assertEquals("https://cdn.example/fallback.m3u8",result.url);
            RecordedRequest first = server.takeRequest();
            RecordedRequest second = server.takeRequest();
            assertEquals("/jx",first.getRequestUrl().encodedPath());
            assertEquals("/fallback",second.getRequestUrl().encodedPath());
            assertEquals("https://vip.example/watch",second.getRequestUrl().queryParameter("url"));
        }
    }

    @Test public void rejectsHtmlParserPagesThatNeedWebViewSniffing() throws Exception {
        assertNull(VodSpiderParserResolver.parseResponse(
                "<html><script>player('https://media.example/video.m3u8')</script></html>"));
    }

    @Test public void rejectsNonHttpParserTemplates() throws Exception {
        try {
            VodSpiderParserResolver.buildRequestUrl("file:///tmp/parser", "https://vip.example/watch");
            throw new AssertionError("non HTTP parser endpoint must be rejected");
        } catch (IllegalArgumentException expected) { }
    }
    @Test public void mergesParserAndMediaHeadersCaseInsensitively() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(200).setBody(
                    "{\"data\":{\"url\":\"https://cdn.example/movie.m3u8\","
                            + "\"headers\":{\"REFERER\":\"https://cdn.example/\","
                            + "\"Cookie\":\"media=1\"}}}"));
            server.start();

            VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                    "{\"parse\":1,\"jx\":\"1\","
                            + "\"url\":\"https://page.example/watch\","
                            + "\"header\":{\"Referer\":\"https://site.example/\"}}");
            java.util.Map<String,String> parserHeaders = new java.util.LinkedHashMap<>();
            parserHeaders.put("referer", "https://parser.example/");
            parserHeaders.put("Cookie", "parser=1");
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> parsers = Collections.singletonList(
                    new VodSpiderSiteConfig.ParserEndpoint("test",server.url("/jx?url=").toString(),
                            1,Collections.emptyList(),parserHeaders));

            VodSpiderParserResolver.Resolved result = VodSpiderParserResolver.resolve(
                    play,play.headers,5,parsers);
            RecordedRequest request = server.takeRequest();
            assertEquals("https://parser.example/",request.getHeader("Referer"));
            assertEquals("parser=1",request.getHeader("Cookie"));
            assertEquals("https://cdn.example/",result.headers.get("REFERER"));
            assertEquals("media=1",result.headers.get("Cookie"));
            assertEquals(2,result.headers.size());
            assertNull(result.headers.get("referer"));
        }
    }


    @Test public void selectsNamedJarMixThenJarJsonAndHttpFallbacks() throws Exception {
        VodSpiderProtocol.PlayResult play=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"playUrl\":\"parse:MixDemo\","
                        + "\"flag\":\"qq\",\"url\":\"https://vip.example/watch\"}");
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured=java.util.Arrays.asList(
                new VodSpiderSiteConfig.ParserEndpoint("HTTP备用","https://json.example/?url=",1),
                new VodSpiderSiteConfig.ParserEndpoint("JsonDemo","JsonDemo",2),
                new VodSpiderSiteConfig.ParserEndpoint("MixDemo","MixDemo",3),
                new VodSpiderSiteConfig.ParserEndpoint("不匹配","WrongFlag",2,
                        Collections.singletonList("m3u8"),Collections.emptyMap()));
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> selected=
                VodSpiderParserResolver.selectCandidates(play,configured);
        assertEquals(3,selected.size());
        assertEquals("MixDemo",selected.get(0).name);
        assertEquals(3,selected.get(0).type);
        assertEquals("JsonDemo",selected.get(1).name);
        assertEquals(2,selected.get(1).type);
        assertEquals("HTTP备用",selected.get(2).name);
        assertEquals(1,selected.get(2).type);
    }

    @Test public void buildsCatVodMixParserMapWithOriginalTypeAndExtension() throws Exception {
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured=java.util.Arrays.asList(
                new VodSpiderSiteConfig.ParserEndpoint("JSON","https://json.example/api?url=",1,
                        Collections.singletonList("qq"),
                        Collections.singletonMap("User-Agent","MyTV-UA")),
                new VodSpiderSiteConfig.ParserEndpoint("JAR Json","ParserA",2));
        java.util.LinkedHashMap<String,java.util.HashMap<String,String>> map=
                VodSpiderParserResolver.buildJsonMixMap(configured);
        assertEquals("1",map.get("JSON").get("type"));
        assertEquals("https://json.example/api?url=",map.get("JSON").get("url"));
        org.json.JSONObject ext=new org.json.JSONObject(map.get("JSON").get("ext"));
        assertEquals("qq",ext.getJSONArray("flag").getString(0));
        assertEquals("MyTV-UA",ext.getJSONObject("header").getString("User-Agent"));
        assertEquals("2",map.get("JAR Json").get("type"));
        assertEquals("ParserA",map.get("JAR Json").get("url"));
    }


    @Test public void appendsCatVodExtToParserUrlsWithoutQueryAndBeforeFragment() throws Exception {
        VodSpiderSiteConfig.ParserEndpoint parser=new VodSpiderSiteConfig.ParserEndpoint(
                "JSON","https://parser.example/jx#section",1,Collections.emptyList(),
                Collections.emptyMap(),new org.json.JSONObject().put("token","site-token").toString());
        String result=VodSpiderParserResolver.parserExtUrl(parser);
        assertNotNull(result);
        assertEquals(true,result.startsWith("https://parser.example/jx?cat_ext="));
        assertEquals(true,result.endsWith("#section"));
        String encoded=result.substring(result.indexOf("cat_ext=")+8,
                result.indexOf("#section"));
        String decoded=new String(java.util.Base64.getUrlDecoder().decode(encoded),
                java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("site-token",new org.json.JSONObject(decoded).getString("token"));
    }

    @Test public void appendsParserExtWithAmpersandWhenEndpointAlreadyHasQuery() throws Exception {
        VodSpiderSiteConfig.ParserEndpoint parser=new VodSpiderSiteConfig.ParserEndpoint(
                "JSON","https://parser.example/jx?token=x",1,Collections.emptyList(),
                Collections.emptyMap(),new org.json.JSONObject().put("quality","4k").toString());
        String result=VodSpiderParserResolver.parserExtUrl(parser);
        assertEquals(true,result.startsWith("https://parser.example/jx?token=x&cat_ext="));
    }

    @Test public void preservesUnknownTvBoxExtensionFieldsForJarParsers() throws Exception {
        VodSpiderSiteConfig.ParserEndpoint parser=new VodSpiderSiteConfig.ParserEndpoint(
                "JAR","ParserA",2,Collections.singletonList("qq"),
                Collections.singletonMap("User-Agent","MyTV-UA"),
                "{\"flag\":[\"qq\"],\"header\":{\"User-Agent\":\"old\"},"
                        +"\"token\":\"site-token\",\"options\":{\"quality\":\"4k\"}}");
        org.json.JSONObject ext=new org.json.JSONObject(
                VodSpiderParserResolver.parserExtJson(parser));
        assertEquals("site-token",ext.getString("token"));
        assertEquals("4k",ext.getJSONObject("options").getString("quality"));
        assertEquals("qq",ext.getJSONArray("flag").getString(0));
        assertEquals("MyTV-UA",ext.getJSONObject("header").getString("User-Agent"));
    }

    @Test public void typeFourRacesMatchingJsonParsersAndReturnsFirstValidUrl() throws Exception {
        try(MockWebServer server=new MockWebServer()){
            server.enqueue(new MockResponse().setResponseCode(503).setBody("unavailable"));
            server.enqueue(new MockResponse().setResponseCode(200).setBody(
                    "{\"data\":{\"url\":\"https://cdn.example/super.m3u8\"}}"));
            server.start();
            VodSpiderProtocol.PlayResult play=VodSpiderProtocol.parsePlayerContent(
                    "{\"parse\":1,\"flag\":\"qq\",\"url\":\"https://vip.example/watch\"}");
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured=java.util.Arrays.asList(
                    new VodSpiderSiteConfig.ParserEndpoint("超级解析","",4),
                    new VodSpiderSiteConfig.ParserEndpoint("A",server.url("/a?url=").toString(),1),
                    new VodSpiderSiteConfig.ParserEndpoint("B",server.url("/b?url=").toString(),1,
                            Collections.singletonList("qq"),Collections.emptyMap()),
                    new VodSpiderSiteConfig.ParserEndpoint("不匹配",server.url("/c?url=").toString(),1,
                            Collections.singletonList("m3u8"),Collections.emptyMap()));
            VodSpiderParserResolver.Resolved resolved=VodSpiderParserResolver.resolve(
                    play,Collections.emptyMap(),5,configured);
            assertEquals("https://cdn.example/super.m3u8",resolved.url);
            assertEquals(2,server.getRequestCount());
        }
    }

    @Test public void rejectsUnknownJarParserClassNames() throws Exception {
        VodSpiderProtocol.PlayResult play=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"playUrl\":\"parse:Missing\","
                        + "\"flag\":\"qq\",\"url\":\"https://vip.example/watch\"}");
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> configured=java.util.Arrays.asList(
                new VodSpiderSiteConfig.ParserEndpoint("bad","../evil",2),
                new VodSpiderSiteConfig.ParserEndpoint("valid","ParserA",2));
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> selected=
                VodSpiderParserResolver.selectCandidates(play,configured);
        assertEquals(1,selected.size());
        assertEquals("valid",selected.get(0).name);
    }


    @Test public void explicitSpiderJxInheritsMatchingConfiguredParserMetadata() throws Exception {
        String endpoint="https://parser.example/jx?url=";
        VodSpiderProtocol.PlayResult play=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\""+endpoint+"\","
                        + "\"flag\":\"qq\",\"url\":\"https://vip.example/watch\"}");
        java.util.Map<String,String> headers=new java.util.LinkedHashMap<>();
        headers.put("User-Agent","Configured-Parser-UA");
        headers.put("Referer","https://parser.example/");
        VodSpiderSiteConfig.ParserEndpoint configured=new VodSpiderSiteConfig.ParserEndpoint(
                "Configured JSON",endpoint,1,Collections.singletonList("qq"),headers,
                "{\"token\":\"site-ext\"}","configured-click");
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> selected=
                VodSpiderParserResolver.selectCandidates(play,Collections.singletonList(configured));
        assertEquals(1,selected.size());
        assertEquals("Configured JSON",selected.get(0).name);
        assertEquals("Configured-Parser-UA",selected.get(0).headers.get("User-Agent"));
        assertEquals("configured-click",selected.get(0).click);
        assertEquals("site-ext",new org.json.JSONObject(selected.get(0).ext).getString("token"));
    }

    @Test public void explicitSpiderJxDoesNotInheritMetadataFromWrongFlag() throws Exception {
        String endpoint="https://parser.example/jx?url=";
        VodSpiderProtocol.PlayResult play=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\""+endpoint+"\","
                        + "\"flag\":\"qq\",\"url\":\"https://vip.example/watch\"}");
        VodSpiderSiteConfig.ParserEndpoint wrongFlag=new VodSpiderSiteConfig.ParserEndpoint(
                "Wrong flag",endpoint,1,Collections.singletonList("m3u8"),
                Collections.singletonMap("User-Agent","Wrong-UA"));
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> selected=
                VodSpiderParserResolver.selectCandidates(play,Collections.singletonList(wrongFlag));
        assertEquals(1,selected.size());
        assertEquals("Spider JSON",selected.get(0).name);
        assertEquals(Collections.emptyMap(),selected.get(0).headers);
    }


    @Test public void parsesFongMiResponseLevelUaRefererAndCookieAliases() throws Exception {
        VodSpiderParserResolver.Resolved result=VodSpiderParserResolver.parseResponse(
                "{\"url\":\"https://cdn.example/movie.m3u8\","
                        + "\"ua\":\"FongMi-UA\","
                        + "\"Referer\":\"https://cdn.example/watch\","
                        + "\"Cookie\":\"sid=123\"}");
        assertNotNull(result);
        assertEquals("FongMi-UA",result.headers.get("User-Agent"));
        assertEquals("https://cdn.example/watch",result.headers.get("Referer"));
        assertEquals("sid=123",result.headers.get("Cookie"));
        assertEquals(3,result.headers.size());
    }

    @Test public void responseLevelHeaderAliasesOverrideNestedHeadersCaseInsensitively() throws Exception {
        VodSpiderParserResolver.Resolved result=VodSpiderParserResolver.parseResponse(
                "{\"url\":\"https://cdn.example/movie.m3u8\","
                        + "\"header\":{\"user-agent\":\"Nested-UA\","
                        + "\"Referer\":\"https://nested.example/\"},"
                        + "\"ua\":\"Response-UA\","
                        + "\"referer\":\"https://response.example/\"}");
        assertEquals(2,result.headers.size());
        assertEquals("Response-UA",result.headers.get("User-Agent"));
        assertEquals("https://response.example/",result.headers.get("referer"));
    }


    @Test public void selectedParserUsesSiteClickThenResultClickAndFallbackKeepsParserClick() throws Exception {
        VodSpiderProtocol.PlayResult play=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"click\":\"result-click\","
                        + "\"jx\":\"https://parser.example/?url=\","
                        + "\"url\":\"https://vip.example/watch\"}");
        VodSpiderSiteConfig.ParserEndpoint selected=new VodSpiderSiteConfig.ParserEndpoint(
                "selected","https://parser.example/?url=",0,Collections.emptyList(),
                Collections.emptyMap(),"","parser-click");
        VodSpiderSiteConfig.ParserEndpoint fallback=new VodSpiderSiteConfig.ParserEndpoint(
                "fallback","https://fallback.example/?url=",0,Collections.emptyList(),
                Collections.emptyMap(),"","fallback-click");
        assertEquals("site-click",VodSpiderParserResolver.resolveParserClick(play,selected,"site-click",0));
        assertEquals("result-click",VodSpiderParserResolver.resolveParserClick(play,selected,"",0));
        assertEquals("fallback-click",VodSpiderParserResolver.resolveParserClick(play,fallback,"site-click",1));
    }


    @Test public void bareSpiderJxWithoutConfiguredDescriptorUsesFongMiWebParser() throws Exception {
        VodSpiderProtocol.PlayResult play=VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\"https://web.example/parse?url=\","
                        + "\"url\":\"https://vip.example/watch\"}");
        java.util.List<VodSpiderSiteConfig.ParserEndpoint> selected=
                VodSpiderParserResolver.selectCandidates(play,Collections.emptyList());
        assertEquals(1,selected.size());
        assertEquals("Spider Web",selected.get(0).name);
        assertEquals(0,selected.get(0).type);
        assertEquals("https://web.example/parse?url=",selected.get(0).url);
    }


    @Test public void type23ExtendedResultRetainsConfiguredParserHeaders() {
        java.util.Map<String,String> request=new java.util.LinkedHashMap<>();
        request.put("User-Agent","Spider-UA");
        java.util.Map<String,String> configuredParser=new java.util.LinkedHashMap<>();
        configuredParser.put("Referer","https://jar-parser.example/");
        configuredParser.put("Cookie","jar=1");
        java.util.Map<String,String> spiderResult=new java.util.LinkedHashMap<>();
        spiderResult.put("referer","https://media.example/watch");
        java.util.Map<String,String> merged=VodSpiderParserResolver.mergeParserResultHeaders(
                request,configuredParser,spiderResult);
        assertEquals("Spider-UA",merged.get("User-Agent"));
        assertEquals("jar=1",merged.get("Cookie"));
        assertEquals("https://media.example/watch",merged.get("referer"));
        assertEquals(3,merged.size());
    }

    @Test public void type4JsonResultRetainsParserHeadersAndResponseOverrides() {
        java.util.Map<String,String> request=new java.util.LinkedHashMap<>();
        request.put("User-Agent","Spider-UA");
        java.util.Map<String,String> parser=new java.util.LinkedHashMap<>();
        parser.put("Referer","https://parser.example/");
        parser.put("Cookie","parser=1");
        java.util.Map<String,String> response=new java.util.LinkedHashMap<>();
        response.put("referer","https://cdn.example/watch");
        java.util.Map<String,String> merged=VodSpiderParserResolver.mergeParserResultHeaders(
                request,parser,response);
        assertEquals("Spider-UA",merged.get("User-Agent"));
        assertEquals("parser=1",merged.get("Cookie"));
        assertEquals("https://cdn.example/watch",merged.get("referer"));
        assertEquals(3,merged.size());
    }


}
