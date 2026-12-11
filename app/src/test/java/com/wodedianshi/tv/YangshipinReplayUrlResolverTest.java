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
                "http://cdn.example/replay/index.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://cdn.example/replay/index.ts"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://user:pass@cdn.example/replay/index.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://localhost/replay/index.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://liverecord.video.cloud.cctv.com/replay/index.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://cdn.example:8443/replay/index.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://cdn.example/replay/index.m3u8#fragment"));
    }

    @Test public void manifestProbeRejectsUnsafeOrRetiredReplayUrlsWithoutNetwork() {
        assertFalse(YangshipinReplayUrlResolver.verifyHlsPlaylist(
                "http://cdn.example/replay/index.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.verifyHlsPlaylist(
                "https://liverecord.video.cloud.cctv.com/replay/index.m3u8"));
        assertFalse(YangshipinReplayUrlResolver.verifyHlsPlaylist(""));
    }

    @Test public void manifestMustAdvertiseAtLeastOneMediaOrVariantResource() {
        assertTrue(YangshipinReplayUrlResolver.hasHlsPlaylistResource(
                "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\nsegment-0001.ts\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertTrue(YangshipinReplayUrlResolver.hasHlsPlaylistResource(
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nvariant/index.m3u8\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertFalse(YangshipinReplayUrlResolver.hasHlsPlaylistResource(
                "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-ENDLIST\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertFalse(YangshipinReplayUrlResolver.hasHlsPlaylistResource(
                "<html>challenge</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test public void firstPlaylistResourceResolvesMediaAndMasterUrisSafely() throws Exception {
        byte[] media = ("#EXTM3U\n#EXTINF:6.0,\nsegments/first.ts\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("segments/first.ts", YangshipinReplayUrlResolver.firstPlaylistResource(media));
        byte[] master = ("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nvariant/index.m3u8\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("variant/index.m3u8", YangshipinReplayUrlResolver.firstPlaylistResource(master));
        byte[] rendition = ("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",URI=\"audio/index.m3u8\"\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("audio/index.m3u8", YangshipinReplayUrlResolver.firstPlaylistResource(rendition));
        byte[] masterWithAudioFirst = ("#EXTM3U\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",URI=\"audio/index.m3u8\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=1800000\nvideo/1080p.m3u8\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("video/1080p.m3u8",
                YangshipinReplayUrlResolver.firstPlaylistResource(masterWithAudioFirst));
        byte[] mediaWithAudioRendition = ("#EXTM3U\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",URI=\"audio/index.m3u8\"\n"
                + "#EXTINF:6.0,\nvideo/segment-0001.ts\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("video/segment-0001.ts",
                YangshipinReplayUrlResolver.firstPlaylistResource(mediaWithAudioRendition));
        assertEquals("", YangshipinReplayUrlResolver.firstPlaylistResource(
                "#EXTM3U\n#EXT-X-ENDLIST\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test public void firstSegmentMustStayOnTheSameHttpsOrigin() throws Exception {
        java.net.URL base = new java.net.URL("https://cdn.example/replay/index.m3u8?token=abc");
        assertTrue(YangshipinReplayUrlResolver.isSameSecureOrigin(
                base, new java.net.URL(base, "segments/first.ts?token=abc")));
        assertFalse(YangshipinReplayUrlResolver.isSameSecureOrigin(
                base, new java.net.URL("http://cdn.example/segments/first.ts")));
        assertFalse(YangshipinReplayUrlResolver.isSameSecureOrigin(
                base, new java.net.URL("https://other.example/segments/first.ts")));
        assertFalse(YangshipinReplayUrlResolver.isSameSecureOrigin(
                base, new java.net.URL("https://cdn.example:8443/segments/first.ts")));
    }

    @Test public void parsesProviderIssuedUrlFromPlainAndGzipJceResponses() throws Exception {
        String expected = "https://cdn.example/replay/segment.m3u8?token=abc";
        assertEquals(expected, YangshipinReplayUrlResolver.parseResponseUrl(
                responsePacket(expected, 0, false)));
        assertEquals(expected, YangshipinReplayUrlResolver.parseResponseUrl(
                responsePacket(expected, 0, true)));
    }

    @Test public void rejectsJceProviderErrorsAndMissingMediaUrl() throws Exception {
        assertEquals("", YangshipinReplayUrlResolver.parseResponseUrl(
                responsePacket("https://cdn.example/replay.m3u8", 7, false)));
        assertEquals("", YangshipinReplayUrlResolver.parseResponseUrl(
                responsePacket("", 0, false)));
        assertEquals("", YangshipinReplayUrlResolver.parseResponseUrl(new byte[] { 19, 0, 0, 0 }));
    }

    @Test public void expiredJceResolutionDeadlineStopsResponseReads() throws Exception {
        try {
            YangshipinReplayUrlResolver.throwIfDeadlineExceeded(System.nanoTime() - 1L);
            fail("expired Yangshipin deadline must stop response reads");
        } catch (java.net.SocketTimeoutException expected) {
            assertTrue(expected.getMessage().contains("deadline"));
        }
        assertEquals(0, YangshipinReplayUrlResolver.remainingTimeoutMillis(
                System.nanoTime() - 1L));
    }

    private static byte[] responsePacket(String url, int errorCode, boolean gzip)
            throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (errorCode == 0) {
            body.write(12); // tag 0, zero-valued Tars integer
        } else {
            body.write(0);  // tag 0, byte-valued Tars integer
            body.write(errorCode);
        }
        if (url != null && !url.isEmpty()) {
            byte[] value = url.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            body.write(0x26); // tag 2, short Tars string
            body.write(value.length);
            body.write(value);
        }
        byte[] responseBody = body.toByteArray();

        ByteArrayOutputStream envelope = new ByteArrayOutputStream();
        envelope.write(0x1d); // tag 1, Tars simple byte list
        envelope.write(0x00); // element type: byte
        envelope.write(0x00); // compact integer length field header
        envelope.write(responseBody.length);
        envelope.write(responseBody);
        byte[] responseCommand = envelope.toByteArray();

        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(38);
        writeInt(payload, responseCommand.length + 17);
        payload.write(1);
        payload.write(new byte[10]);
        payload.write(responseCommand);
        payload.write(40);
        byte[] rawPayload = payload.toByteArray();
        byte[] encodedPayload = rawPayload;
        if (gzip) {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream stream =
                    new java.util.zip.GZIPOutputStream(compressed)) {
                stream.write(rawPayload);
            }
            encodedPayload = compressed.toByteArray();
        }

        byte[] header = new byte[89];
        header[0] = 19;
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(header)
                .order(java.nio.ByteOrder.BIG_ENDIAN);
        buffer.putInt(1, header.length + encodedPayload.length + 1);
        buffer.putInt(21, gzip ? 2 : 0);
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        packet.write(header);
        packet.write(encodedPayload);
        packet.write(3);
        return packet.toByteArray();
    }

    private static void writeInt(ByteArrayOutputStream output, int value) {
        output.write((value >>> 24) & 0xff);
        output.write((value >>> 16) & 0xff);
        output.write((value >>> 8) & 0xff);
        output.write(value & 0xff);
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
