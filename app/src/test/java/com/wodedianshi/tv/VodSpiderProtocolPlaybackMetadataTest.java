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

    @Test public void negativeProviderPositionIsClampedToZero() throws Exception {
        VodSpiderProtocol.PlayResult result = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":0,\"url\":\"https://cdn.example/play?id=1\","
                        + "\"position\":-500}");
        assertEquals(0L, result.startPositionMs);
    }
}
