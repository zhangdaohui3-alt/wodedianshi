package com.wodedianshi.tv;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;

public class YangshipinReplayUrlResolverTest {
    @Test public void rejectsInvalidCctvIdentityAndUnsafeMediaUrls() {
        assertFalse(YangshipinReplayUrlResolver.validIdentity("CCTV1", "2024078201"));
        assertFalse(YangshipinReplayUrlResolver.validIdentity("600001859", "../sid"));
        assertTrue(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://cdn.example/replay/index.m3u8?token=abc"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "file:///sdcard/replay.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://cdn.example/replay/index.ts"));
    }

    @Test public void boundedGunzipAcceptsNormalResponse() throws Exception {
        byte[] source = "small replay response".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(source);
        }
        assertArrayEquals(source, YangshipinReplayUrlResolver.gunzip(compressed.toByteArray()));
    }

    @Test public void boundedGunzipRejectsOversizedExpandedResponse() throws Exception {
        byte[] source = new byte[1024 * 1024 + 1];
        Arrays.fill(source, (byte) 'A');
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(source);
        }
        try {
            YangshipinReplayUrlResolver.gunzip(compressed.toByteArray());
            fail("oversized decompressed response must be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("too large"));
        }
    }
}
