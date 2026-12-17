package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodPlaybackSourceParserTest {
    @Test public void parsesMultipleLinesAndEpisodes() {
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "第一集$https://a.example/1.m3u8#第二集$https://a.example/2.m3u8"
                        + "$$$正片$https://b.example/movie.mp4");
        assertEquals(2, result.sources.size());
        assertEquals("线路A", result.sources.get(0).name);
        assertEquals(2, result.sources.get(0).episodes.size());
        assertEquals("第二集", result.sources.get(0).episodes.get(1).name);
        assertEquals("线路B", result.sources.get(1).name);
        assertEquals(3, result.episodeCount());
    }

    @Test public void rejectsUnsafeAndMalformedAddresses() {
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                "线路", "坏地址$javascript:alert(1)#本地文件$file:///etc/passwd"
                        + "#缺少地址$#安全地址$https://media.example/video.m3u8");
        assertEquals(1, result.sources.size());
        assertEquals(1, result.episodeCount());
        assertEquals(3, result.rejectedEpisodes);
    }

    @Test public void acceptsBothHttpAndHttpsPlaybackLines() {
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "正片$http://media.example/a.mp4$$$正片$https://media.example/b.mp4");
        assertEquals(2, result.sources.size());
        assertEquals(2, result.episodeCount());
        assertEquals("http://media.example/a.mp4", result.sources.get(0).episodes.get(0).url);
    }

    @Test public void missingLineNamesReceiveStableFallbackNames() {
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                "", "正片$https://media.example/a.mp4$$$备用$https://media.example/b.mp4");
        assertEquals("线路 1", result.sources.get(0).name);
        assertEquals("线路 2", result.sources.get(1).name);
    }

    @Test public void acceptsDirectMediaUrlsWithoutEpisodeNameDelimiter() {
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                "直链线路", "https://media.example/movie.m3u8");
        assertEquals(1, result.episodeCount());
        assertEquals("正片", result.sources.get(0).episodes.get(0).name);
        assertEquals("https://media.example/movie.m3u8",
                result.sources.get(0).episodes.get(0).url);
    }

    @Test public void acceptsMixedNamedAndDirectEpisodes() {
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                "线路A", "第一集$https://media.example/1.m3u8#https://media.example/full.mp4");
        assertEquals(2, result.episodeCount());
        assertEquals("正片", result.sources.get(0).episodes.get(1).name);
    }

    @Test public void rejectsUrlsContainingCredentials() {
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                "线路", "正片$https://user:pass@media.example/video.mp4");
        assertTrue(result.sources.isEmpty());
        assertEquals(1, result.rejectedEpisodes);
    }

    @Test public void capsUntrustedLineAndEpisodeCounts() {
        StringBuilder names = new StringBuilder();
        StringBuilder urls = new StringBuilder();
        for (int i = 0; i < 140; i++) {
            if (i > 0) { names.append("$$$"); urls.append("$$$"); }
            names.append("L").append(i);
            urls.append("E$https://media.example/").append(i).append(".mp4");
        }
        VodPlaybackSourceParser.Result result = VodPlaybackSourceParser.parse(
                names.toString(), urls.toString());
        assertEquals(128, result.sources.size());
        assertEquals("L127", result.sources.get(127).name);
    }
}
