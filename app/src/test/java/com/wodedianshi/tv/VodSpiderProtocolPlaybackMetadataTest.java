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

    @Test public void parsesCatVodDanmakuAndDrmMetadataForDirectAndParserResults() throws Exception {
        String payload = "{\"parse\":0,\"url\":\"https://cdn.example/movie.mpd\","
                + "\"danmaku\":[{\"url\":\"https://cdn.example/comments.xml\",\"name\":\"弹幕\"},"
                + "{\"url\":\"file:///unsafe.xml\"}],"
                + "\"drm\":{\"key\":\"0123456789abcdef\",\"type\":\"clearkey\","
                + "\"header\":{\"Authorization\":\"Bearer token\"},\"forceKey\":true}}";
        VodSpiderProtocol.PlayResult direct = VodSpiderProtocol.parsePlayerContent(payload);
        assertEquals(1, direct.danmaku.size());
        assertEquals("弹幕", direct.danmaku.get(0).name);
        assertEquals("https://cdn.example/comments.xml", direct.danmaku.get(0).url);
        assertEquals("clearkey", direct.drm.type);
        assertEquals("0123456789abcdef", direct.drm.key);
        assertEquals("Bearer token", direct.drm.headers.get("Authorization"));
        assertTrue(direct.drm.forceKey);

        VodSpiderProtocol.PlayResult parser = VodSpiderProtocol.parsePlayerContent(
                payload.replace("\"parse\":0", "\"parse\":1"));
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER, parser.kind);
        assertEquals(1, parser.danmaku.size());
        assertEquals("clearkey", parser.drm.type);
    }

    @Test public void ignoresMalformedOptionalDanmakuAndEmptyDrmMetadata() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"url\":\"https://cdn.example/movie.mp4\","
                + "\"danmaku\":[null,{\"url\":\"javascript:alert(1)\"}],"
                + "\"drm\":{}}");
        assertTrue(result.danmaku.isEmpty());
        assertEquals(null, result.drm);
    }


    @Test public void acceptsCatVodDanmakuStringObjectAliasesAndDeduplicates() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"url\":\"https://cdn.example/movie.mp4\","
                + "\"danmaku\":[\"https://cdn.example/a.xml\","
                + "{\"src\":\"https://cdn.example/b.xml\",\"label\":\"备用弹幕\",\"headers\":{\"Referer\":\"https://source.example/\"}},"
                + "{\"v\":\"https://cdn.example/a.xml\"},"
                + "{\"url\":\"file:///unsafe.xml\"}]}" );
        assertEquals(2, result.danmaku.size());
        assertEquals("https://cdn.example/a.xml", result.danmaku.get(0).url);
        assertEquals("备用弹幕", result.danmaku.get(1).name);
        assertEquals("https://source.example/", result.danmaku.get(1).headers.get("Referer"));
    }

    @Test public void negativeProviderPositionIsClampedToZero() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://cdn.example/play?id=1\","
                        + "\"position\":-500}");
        assertEquals(0L, result.startPositionMs);
    }

    @Test public void infersCatVodSubtitleFormatAndPreservesAutoselectFlags() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://cdn.example/movie.m3u8\","
                        + "\"subs\":["
                        + "{\"url\":\"https://cdn.example/zh.srt?token=abc\",\"name\":\"简体中文\",\"flag\":4},"
                        + "{\"url\":\"https://cdn.example/en.vtt#captions\",\"name\":\"English\",\"flag\":5},"
                        + "{\"url\":\"https://cdn.example/no-extension\",\"flag\":4}]}"
        );
        assertEquals(2, result.subtitles.size());
        assertEquals("application/x-subrip", result.subtitles.get(0).mimeType);
        assertEquals(4, result.subtitles.get(0).flag);
        assertEquals("text/vtt", result.subtitles.get(1).mimeType);
        assertEquals(5, result.subtitles.get(1).flag);
    }

}
