package com.wodedianshi.tv;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;

public class YangshipinReplayUrlResolverTest {
    @Test public void encodesExplicitPidSidAndMillisecondWindowAsJceFields() {
        byte[] body = YangshipinReplayUrlResolver.encodeReplayBody(
                "600001859", "2024078201", 1700000000000L, 1700003600000L, "fhd");
        assertEquals(38, body.length);
        assertEquals(0x06, body[0] & 255);   // string, tag 0: pid
        assertEquals(9, body[1] & 255);
        assertEquals(0x16, body[11] & 255);  // string, tag 1: sid
        assertEquals(0x22, body[23] & 255);  // 32-bit integer, tag 2: start Unix seconds
        assertEquals(1700000000,
                ByteBuffer.wrap(body, 24, 4).order(ByteOrder.BIG_ENDIAN).getInt());
        assertEquals(0x32, body[28] & 255);  // 32-bit integer, tag 3: end Unix seconds
        assertEquals(1700003600,
                ByteBuffer.wrap(body, 29, 4).order(ByteOrder.BIG_ENDIAN).getInt());
        assertEquals(0x46, body[33] & 255);  // string, tag 4: stream
    }

    @Test public void wrapsRequestInCompressedCctvJceEnvelope() throws Exception {
        byte[] packet = YangshipinReplayUrlResolver.buildRequestPacket(
                "600001859", "2024078201", 1700000000000L, 1700003600000L,
                "fhd", 1234567, "0123456789abcdef0123456789abcdef");
        assertEquals(19, packet[0] & 255);
        assertEquals(packet.length,
                ByteBuffer.wrap(packet, 1, 4).order(ByteOrder.BIG_ENDIAN).getInt());
        assertEquals(25312,
                ByteBuffer.wrap(packet, 9, 2).order(ByteOrder.BIG_ENDIAN).getShort() & 0xffff);
        assertEquals(3, packet[packet.length - 1] & 255);
        assertTrue(packet.length > 100);
    }

    @Test public void decodesSuccessfulJceResponseToProviderHlsUrl() throws Exception {
        String expected = "https://hls.cctv.cn/archive/2024078203.m3u8";
        assertEquals(expected, YangshipinReplayUrlResolver.parseResponseUrl(
                responsePacket(expected, 0)));
    }

    @Test public void rejectsProviderErrorAndMalformedResponse() throws Exception {
        assertEquals("", YangshipinReplayUrlResolver.parseResponseUrl(
                responsePacket("https://hls.cctv.cn/archive/a.m3u8", 17)));
        assertEquals("", YangshipinReplayUrlResolver.parseResponseUrl(new byte[]{19, 0, 0, 0}));
        assertEquals("", YangshipinReplayUrlResolver.parseResponseUrl(null));
    }

    @Test public void requiresExplicitNumericProviderIdentityAndValidHlsUrl() {
        assertTrue(YangshipinReplayUrlResolver.validIdentity("600001859", "2024078201"));
        assertFalse(YangshipinReplayUrlResolver.validIdentity("CCTV1", "2024078201"));
        assertFalse(YangshipinReplayUrlResolver.validIdentity("600001859", ""));
        assertTrue(YangshipinReplayUrlResolver.isSafeHlsUrl(
                "https://hls.cctv.cn/archive/program.m3u8?token=abc"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl("file:///etc/passwd"));
        assertFalse(YangshipinReplayUrlResolver.isSafeHlsUrl("https://example.com/live.mp4"));
    }

    @Test public void completesRequestAndResponseThroughInjectedTransport() throws Exception {
        final byte[][] captured = new byte[1][];
        final String expected = "https://hls.cctv.cn/archive/cctv1.m3u8?token=mock";
        String resolved = YangshipinReplayUrlResolver.resolveReplayUrl(
                "600001859", "2024078201", 1700000000000L, 1700003600000L,
                "fhd", packet -> {
                    captured[0] = packet;
                    return responsePacket(expected, 0);
                }, 1234567, "0123456789abcdef0123456789abcdef");
        assertEquals(expected, resolved);
        assertNotNull(captured[0]);
        assertEquals(25312,
                ByteBuffer.wrap(captured[0], 9, 2).order(ByteOrder.BIG_ENDIAN).getShort() & 0xffff);
    }

    @Test public void channelRouteUsesExplicitCctvOnePidSidAndProgrammeWindow() throws Exception {
        final byte[][] captured = new byte[1][];
        String resolved = YangshipinReplayUrlResolver.resolveReplayUrlForChannel(
                "CCTV-1", 1700000000000L, 1700003600000L, packet -> {
                    captured[0] = packet;
                    return responsePacket(
                            "https://hls.cctv.cn/archive/cctv1.m3u8", 0);
                }, 1234567, "0123456789abcdef0123456789abcdef");
        assertEquals("https://hls.cctv.cn/archive/cctv1.m3u8", resolved);
        assertNotNull(captured[0]);
        assertEquals(25312,
                ByteBuffer.wrap(captured[0], 9, 2).order(ByteOrder.BIG_ENDIAN).getShort() & 0xffff);
        assertEquals("", YangshipinReplayUrlResolver.resolveReplayUrlForChannel(
                "CCTV-1 综合高清", 1700000000000L, 1700003600000L,
                packet -> responsePacket("https://hls.cctv.cn/a.m3u8", 0),
                1234567, "0123456789abcdef0123456789abcdef"));
    }

    @Test public void injectedTransportRejectsProviderErrorAndUnsafeMediaUrl() throws Exception {
        String failed = YangshipinReplayUrlResolver.resolveReplayUrl(
                "600001859", "2024078201", 1700000000000L, 1700003600000L,
                "fhd", packet -> responsePacket(
                        "https://hls.cctv.cn/archive/cctv1.m3u8", 17),
                1234567, "0123456789abcdef0123456789abcdef");
        assertEquals("", failed);
        String unsafe = YangshipinReplayUrlResolver.resolveReplayUrl(
                "600001859", "2024078201", 1700000000000L, 1700003600000L,
                "fhd", packet -> responsePacket("https://example.com/not-video.mp4", 0),
                1234567, "0123456789abcdef0123456789abcdef");
        assertEquals("", unsafe);
    }

    private static byte[] responsePacket(String url, int error) throws Exception {
        byte[] text = url.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream fields = new ByteArrayOutputStream();
        fields.write(0x0c); // tag 0, compact zero: provider error code
        fields.write(0x26); // tag 2, short string
        fields.write(text.length);
        fields.write(text);
        fields.write(0x0b); // struct end
        if (error != 0) fields = errorResponse(url, error);
        byte[] responseBody = fields.toByteArray();
        if (responseBody.length > 127) throw new IllegalArgumentException("fixture too large");
        ByteArrayOutputStream envelope = new ByteArrayOutputStream();
        envelope.write(0x1d); // tag 1, simple byte list
        envelope.write(0x00); // list element type byte
        envelope.write(0x00); // compact size integer
        envelope.write(responseBody.length);
        envelope.write(responseBody);
        envelope.write(0x0b); // outer response struct end

        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        inner.write(38);
        inner.write(new byte[]{0, 0, 0, 0});
        inner.write(1);
        inner.write(new byte[10]);
        inner.write(envelope.toByteArray());
        inner.write(40);
        ByteArrayOutputStream zipped = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(zipped)) {
            gzip.write(inner.toByteArray());
        }
        byte[] compressed = zipped.toByteArray();

        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        packet.write(19);
        packet.write(new byte[4]);
        packet.write(new byte[16]);
        packet.write(new byte[]{0, 0, 0, 2}); // compressed flag at outer offset 21
        packet.write(new byte[64]);
        packet.write(compressed);
        packet.write(3);
        byte[] result = packet.toByteArray();
        ByteBuffer.wrap(result, 1, 4).order(ByteOrder.BIG_ENDIAN).putInt(result.length);
        return result;
    }

    private static ByteArrayOutputStream errorResponse(String url, int error) throws Exception {
        byte[] text = url.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream fields = new ByteArrayOutputStream();
        fields.write(0x02); // tag 0, 32-bit integer
        fields.write(new byte[]{0, 0, 0, (byte) error});
        fields.write(0x26);
        fields.write(text.length);
        fields.write(text);
        fields.write(0x0b);
        return fields;
    }
}
