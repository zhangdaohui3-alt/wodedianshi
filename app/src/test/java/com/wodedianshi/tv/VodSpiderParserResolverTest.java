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
        assertEquals(3, selected.size());
        assertEquals("Spider JX", selected.get(0).name);
        assertEquals("fallback one", selected.get(1).name);
        assertEquals("fallback two", selected.get(2).name);
    }

    @Test public void failedSpiderJxFallsThroughToConfiguredHttpParser() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(503).setBody("temporarily unavailable"));
            server.enqueue(new MockResponse().setResponseCode(200).setBody(
                    "{\"code\":0,\"data\":{\"url\":\"https://cdn.example/fallback.m3u8\"}}"));
            server.start();

            String base = server.url("/").toString();
            VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                    "{\"parse\":1,\"jx\":\""+base+"jx?url=\","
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

    @Test public void spiderPlayerContentHeadersAreForwardedToParserRequest() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(200)
                    .setBody("https://cdn.example/resolved.m3u8"));
            server.start();
            VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                    "{\"parse\":1,\"jx\":\""+server.url("/jx?url=").toString()+"\","
                            + "\"url\":\"https://vip.example/watch\","
                            + "\"header\":{\"User-Agent\":\"Spider-UA\","
                            + "\"Referer\":\"https://provider.example/\"}}");
            VodSpiderParserResolver.Resolved result = VodSpiderParserResolver.resolve(
                    play, Collections.singletonMap("Accept", "application/json"), 5,
                    Collections.emptyList());
            assertEquals("https://cdn.example/resolved.m3u8", result.url);
            assertEquals("application/json", result.headers.get("Accept"));
            assertEquals("Spider-UA", result.headers.get("User-Agent"));
            RecordedRequest request = server.takeRequest();
            assertEquals("Spider-UA", request.getHeader("User-Agent"));
            assertEquals("https://provider.example/", request.getHeader("Referer"));
            assertEquals("application/json", request.getHeader("Accept"));
        }
    }


    @Test public void collectsEverySuccessfulParserAsSameEpisodeFallbackRoute() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(503).setBody("jx unavailable"));
            server.enqueue(new MockResponse().setResponseCode(200)
                    .setBody("https://cdn-a.example/episode-1.m3u8"));
            server.enqueue(new MockResponse().setResponseCode(200)
                    .setBody("{\"data\":{\"url\":\"https://cdn-b.example/episode-1.m3u8\","
                            + "\"headers\":{\"Referer\":\"https://cdn-b.example/\"}}}"));
            server.start();
            String base = server.url("/").toString();
            VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                    "{\"parse\":1,\"jx\":\""+base+"jx?url=\","
                            + "\"flag\":\"hls\","
                            + "\"url\":\"https://vip.example/watch/episode-1\","
                            + "\"header\":{\"User-Agent\":\"Spider-UA\"}}");
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> parsers = java.util.Arrays.asList(
                    new VodSpiderSiteConfig.ParserEndpoint("备用解析A", base+"a?url=", 1),
                    new VodSpiderSiteConfig.ParserEndpoint("备用解析B", base+"b?url=", 1));
            java.util.List<VodSpiderParserResolver.Resolved> resolved =
                    VodSpiderParserResolver.resolveAll(play,
                            Collections.singletonMap("Accept", "application/json"), 5, parsers);
            assertEquals(2, resolved.size());
            assertEquals("备用解析A", resolved.get(0).parserName);
            assertEquals("备用解析B", resolved.get(1).parserName);
            assertEquals("application/json", resolved.get(0).headers.get("Accept"));
            assertEquals("Spider-UA", resolved.get(1).headers.get("User-Agent"));
            VodEpisodeRoutePolicy.RouteGroup group =
                    VodEpisodeRoutePolicy.Candidate.spiderResolvedPlayResults(
                            "provider:catvod:series", "episode:series:1:1", "第1集", resolved);
            assertEquals(2, group.candidates.size());
            assertEquals("https://cdn-a.example/episode-1.m3u8", group.candidates.get(0).url);
            assertEquals("https://cdn-b.example/episode-1.m3u8", group.candidates.get(1).url);
            assertEquals("provider:catvod:series", group.candidates.get(1).sourceId);
            assertEquals("episode:series:1:1", group.candidates.get(1).episodeId);
            assertEquals(1, VodEpisodeRoutePolicy.nextCandidateIndex(group.candidates,
                    group.candidates.get(0).url));
            assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(group.candidates,
                    group.candidates.get(1).url));
        }
    }


    @Test public void parserResponseKeepsHeaderDistinctRoutesAndDeduplicatesExactDuplicates() throws Exception {
        java.util.List<VodSpiderParserResolver.Resolved> routes =
                VodSpiderParserResolver.parseResponses(
                        "{\"url\":\"https://cdn.example/a.m3u8\","
                                + "\"headers\":{\"Referer\":\"https://first.example/\"},"
                                + "\"data\":[{\"url\":\"https://cdn.example/a.m3u8\","
                                + "\"headers\":{\"Referer\":\"https://second.example/\"}},"
                                + "{\"url\":\"https://cdn.example/a.m3u8\","
                                + "\"headers\":{\"Referer\":\"https://first.example/\"}},"
                                + "{\"url\":\"https://cdn.example/b.m3u8\"}]}");
        assertEquals(3, routes.size());
        assertEquals("https://first.example/", routes.get(0).headers.get("Referer"));
        assertEquals("https://second.example/", routes.get(1).headers.get("Referer"));
        assertEquals("https://cdn.example/b.m3u8", routes.get(2).url);
    }

    @Test public void keepsSameMediaUrlWhenAuthenticationHeadersDiffer() throws Exception {
        java.util.List<VodSpiderParserResolver.Resolved> routes =
                VodSpiderParserResolver.parseResponses(
                        "{\"data\":["
                                + "{\"url\":\"https://cdn.example/shared.m3u8\","
                                + "\"headers\":{\"Authorization\":\"Bearer A\"}},"
                                + "{\"url\":\"https://cdn.example/shared.m3u8\","
                                + "\"headers\":{\"Authorization\":\"Bearer B\"}},"
                                + "{\"url\":\"https://cdn.example/shared.m3u8\","
                                + "\"headers\":{\"Authorization\":\"Bearer A\"}}]}");
        assertEquals(2, routes.size());
        assertEquals("Bearer A", routes.get(0).headers.get("Authorization"));
        assertEquals("Bearer B", routes.get(1).headers.get("Authorization"));
    }

    @Test public void extractsEveryMediaUrlFromParserJsonArraysAndInheritsHeaders() throws Exception {
        java.util.List<VodSpiderParserResolver.Resolved> routes =
                VodSpiderParserResolver.parseResponses(
                        "{\"headers\":{\"Referer\":\"https://parent.example/\"},"
                                + "\"data\":[{\"url\":\"https://cdn.example/a.m3u8\"},"
                                + "{\"playUrl\":\"https://cdn.example/b.m3u8\","
                                + "\"header\":{\"User-Agent\":\"MyTV-Test\"}}]}");
        assertEquals(2, routes.size());
        assertEquals("https://cdn.example/a.m3u8", routes.get(0).url);
        assertEquals("https://parent.example/", routes.get(0).headers.get("Referer"));
        assertEquals("https://cdn.example/b.m3u8", routes.get(1).url);
        assertEquals("https://parent.example/", routes.get(1).headers.get("Referer"));
        assertEquals("MyTV-Test", routes.get(1).headers.get("User-Agent"));
    }
}