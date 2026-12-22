package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** CatVod playerContent format and seek metadata must survive protocol parsing. */
public class VodSpiderProtocolPlaybackMetadataTest {
    @Test public void parsesManifestFormatAndProviderStartPosition() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://cdn.example/play?id=1\","
                        + "\"format\":\"m3u8\",\"position\":120000}");
        assertEquals(VodSpiderProtocol.PlayKind.DIRECT, result.kind);
        assertEquals("m3u8", result.format);
        assertEquals(120000L, result.startPositionMs);
    }

    @Test public void parserRequiredResponseAlsoRetainsFormatAndPosition() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"url\":\"https://page.example/watch/1\","
                        + "\"format\":\"application/dash+xml\",\"position\":45000}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER, result.kind);
        assertEquals("application/dash+xml", result.format);
        assertEquals(45000L, result.startPositionMs);
        assertTrue(result.parser.isEmpty());
    }

    @Test public void parsesCatVodSubtitlesAndDefaultForcedFlags() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://cdn.example/movie.m3u8\","
                        + "\"subs\":["
                        + "{\"url\":\"https://cdn.example/zh.srt\",\"name\":\"简体中文\",\"lang\":\"zh\",\"format\":\"srt\",\"flag\":1},"
                        + "{\"url\":\"https://cdn.example/en.vtt\",\"name\":\"English\",\"format\":\"vtt\",\"flag\":2},"
                        + "{\"url\":\"file:///private.srt\",\"format\":\"srt\"},"
                        + "{\"url\":\"https://cdn.example/unknown.bin\",\"format\":\"unknown\"}]}");
        assertEquals(2, result.subtitles.size());
        assertEquals("application/x-subrip", result.subtitles.get(0).mimeType);
        assertEquals(1, result.subtitles.get(0).flag);
        assertEquals("text/vtt", result.subtitles.get(1).mimeType);
        assertEquals(2, result.subtitles.get(1).flag);
    }

    @Test public void parsesSkipSegmentsAndAllowsOpenEndedEnding() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://cdn.example/movie.m3u8\","
                        + "\"skips\":["
                        + "{\"type\":\"opening\",\"start\":0,\"end\":90000},"
                        + "{\"type\":\"middle\",\"start\":300000,\"end\":330000},"
                        + "{\"type\":\"ending\",\"start\":540000},"
                        + "{\"type\":\"invalid\",\"start\":1,\"end\":2},"
                        + "{\"type\":\"opening\",\"start\":20,\"end\":10}]}");
        assertEquals(3, result.skips.size());
        assertEquals("opening", result.skips.get(0).type);
        assertEquals(90000L, result.skips.get(0).endMs);
        assertEquals("ending", result.skips.get(2).type);
        assertEquals(-1L, result.skips.get(2).endMs);
    }

    @Test public void parserRequiredResponseRetainsSubtitleAndSkipMetadata() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"url\":\"https://page.example/watch/1\","
                        + "\"subs\":[{\"url\":\"https://cdn.example/sub.vtt\",\"format\":\"vtt\"}],"
                        + "\"skips\":[{\"type\":\"opening\",\"start\":1000,\"end\":5000}]}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER, result.kind);
        assertEquals(1, result.subtitles.size());
        assertEquals(1, result.skips.size());
    }

    @Test public void negativeProviderPositionIsClampedToZero() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://cdn.example/play?id=1\","
                        + "\"position\":-500}");
        assertEquals(0L, result.startPositionMs);
    }
}
