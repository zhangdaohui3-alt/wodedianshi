package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodT4PlaybackParserTest {
    @Test public void preservesOpaqueIdsAndSeparatesPlaybackLines() {
        List<VodT4PlaybackParser.Episode> episodes =
                VodT4PlaybackParser.parseEpisodes("migu$$$backup",
                        "第1集$guid-123#第2集$https://cdn.example/2.m3u8"
                                + "$$$第1集$opaque-456");
        assertEquals(3, episodes.size());
        assertEquals("guid-123", episodes.get(0).playId);
        assertFalse(episodes.get(0).isDirect());
        assertTrue(episodes.get(1).isDirect());
        assertEquals("backup", episodes.get(2).lineName);
    }

    @Test public void rejectsUnsafeSchemesAndMalformedEpisodes() {
        List<VodT4PlaybackParser.Episode> episodes =
                VodT4PlaybackParser.parseEpisodes("line",
                        "bad$javascript:alert(1)#empty$#good$opaque-id");
        assertEquals(1, episodes.size());
        assertEquals("opaque-id", episodes.get(0).playId);
    }

    @Test public void parsesDirectPlayResponseAndNestedDataUrl() throws Exception {
        assertEquals("https://cdn.example/a.m3u8",
                VodT4PlaybackParser.parsePlayResponse("https://cdn.example/a.m3u8"));
        assertEquals("https://cdn.example/b.mp4",
                VodT4PlaybackParser.parsePlayResponse(
                        "{\"code\":0,\"data\":{\"url\":\"https://cdn.example/b.mp4\"}}"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void blocksResponsesThatRequireExternalParsing() throws Exception {
        VodT4PlaybackParser.parsePlayResponse(
                "{\"parse\":1,\"url\":\"https://cdn.example/a.m3u8\"}");
    }

    @Test public void ignoresParserMarkerOnUnselectedSiblingResult() throws Exception {
        VodT4PlaybackParser.PlayResult result = VodT4PlaybackParser.parsePlayResult(
                "{\"data\":{\"url\":\"https://cdn.example/direct.m3u8\"},"
                        + "\"result\":{\"parse\":1,\"url\":\"https://page.example/watch\"}}");
        assertEquals("https://cdn.example/direct.m3u8", result.url);
    }

    @Test public void exposesExplicitJxEndpointForExternalResolution() throws Exception {
        VodT4PlaybackParser.PlayResult result=VodT4PlaybackParser.parsePlayResult(
                "{\"data\":{\"url\":\"https://page.example/watch\","
                        + "\"jx\":\"https://parser.example/?url=\"}}");
        assertTrue(result.requiresParser);
        assertEquals("https://parser.example/?url=",result.parserUrl);
        assertEquals("https://page.example/watch",result.pageUrl);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsExternalParseMarkerWithoutExecutableEndpoint() throws Exception {
        VodT4PlaybackParser.parsePlayResult(
                "{\"parse\":1,\"url\":\"https://page.example/watch\"}");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonHttpPlaybackResponse() throws Exception {
        VodT4PlaybackParser.parsePlayResponse("{\"url\":\"file:///sdcard/movie.mp4\"}");
    }

    @Test public void parsesTvboxArrayAndObjectUrlsWithHeaders() throws Exception {
        VodT4PlaybackParser.PlayResult array = VodT4PlaybackParser.parsePlayResult(
                "{\"url\":[\"高清\",\"https://cdn.example/a.m3u8\"],"
                        + "\"header\":{\"Referer\":\"https://site.example/\",\"User-Agent\":\"MyTV\"}}");
        assertEquals("https://cdn.example/a.m3u8", array.url);
        assertEquals("https://site.example/", array.headers.get("Referer"));
        assertEquals("MyTV", array.headers.get("User-Agent"));

        VodT4PlaybackParser.PlayResult object = VodT4PlaybackParser.parsePlayResult(
                "{\"url\":{\"values\":[{\"n\":\"线路1\",\"v\":\"https://cdn.example/b.mp4\"}]},"
                        + "\"headers\":\"{\\\"Cookie\\\":\\\"sid=1\\\"}\"}");
        assertEquals("https://cdn.example/b.mp4", object.url);
        assertEquals("sid=1", object.headers.get("Cookie"));
    }

    @Test public void doesNotMixHeadersFromUnselectedSiblingResult() throws Exception {
        VodT4PlaybackParser.PlayResult result = VodT4PlaybackParser.parsePlayResult(
                "{\"header\":{\"User-Agent\":\"MyTV\"},"
                        + "\"data\":{\"url\":\"https://cdn.example/data.m3u8\","
                        + "\"header\":{\"Referer\":\"https://data.example/\"}},"
                        + "\"result\":{\"url\":\"https://cdn.example/result.m3u8\","
                        + "\"headers\":{\"Referer\":\"https://result.example/\","
                        + "\"Cookie\":\"wrong=1\"}}}");
        assertEquals("https://cdn.example/data.m3u8", result.url);
        assertEquals("https://data.example/", result.headers.get("Referer"));
        assertEquals("MyTV", result.headers.get("User-Agent"));
        assertFalse(result.headers.containsKey("Cookie"));
    }

    @Test public void prefersNestedPlaybackUrlToKeepUrlAndHeadersPaired() throws Exception {
        VodT4PlaybackParser.PlayResult result = VodT4PlaybackParser.parsePlayResult(
                "{\"url\":\"https://wrapper.example/redirect\","
                        + "\"header\":{\"Referer\":\"https://wrapper.example/\"},"
                        + "\"data\":{\"url\":\"https://cdn.example/episode.m3u8\","
                        + "\"headers\":{\"Referer\":\"https://cdn.example/\"}}}");
        assertEquals("https://cdn.example/episode.m3u8", result.url);
        assertEquals("https://cdn.example/", result.headers.get("Referer"));
    }

    @Test public void doesNotMixHeadersFromNestedObjectWithoutSelectedUrl() throws Exception {
        VodT4PlaybackParser.PlayResult result = VodT4PlaybackParser.parsePlayResult(
                "{\"url\":\"https://cdn.example/a.m3u8\","
                        + "\"header\":{\"Referer\":\"https://outer.example/\"},"
                        + "\"data\":{\"headers\":{\"referer\":\"https://inner.example/\","
                        + "\"Cookie\":\"sid=1\"}}}");
        // The root object owns the selected media URL. Headers from a separate
        // nested object without that URL must not be mixed into this playback.
        assertEquals("https://outer.example/", result.headers.get("Referer"));
        assertFalse(result.headers.containsKey("Cookie"));
        assertEquals(1, result.headers.size());
    }

    @Test(expected = IllegalArgumentException.class)
    public void blocksExternalParserAlias() throws Exception {
        VodT4PlaybackParser.parsePlayResult(
                "{\"parses\":1,\"url\":\"https://cdn.example/a.m3u8\"}");
    }
}
