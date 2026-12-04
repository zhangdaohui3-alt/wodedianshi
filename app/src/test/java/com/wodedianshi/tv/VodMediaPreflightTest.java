package com.wodedianshi.tv;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class VodMediaPreflightTest {
    @Test public void officialCctvMediaMustRemainOnTrustedHttpsHosts() {
        assertTrue(VodMediaPreflight.isOfficialCctvMediaAddress("https://hls.cntv.cn/live/index.m3u8"));
        assertTrue(VodMediaPreflight.isOfficialCctvMediaAddress("https://cdn.cctv.com/video/index.m3u8"));
        assertFalse(VodMediaPreflight.isOfficialCctvMediaAddress("http://hls.cntv.cn/live/index.m3u8"));
        assertFalse(VodMediaPreflight.isOfficialCctvMediaAddress("https://cntv.cn.evil.example/video.m3u8"));
        assertFalse(VodMediaPreflight.isOfficialCctvMediaAddress("https://example.com/video.m3u8"));
    }

    @Test public void publicPreflightAcceptsHttpAndHttpsButRejectsLocalTargets() {
        assertTrue(VodMediaPreflight.isSafePublicHttpAddress("https://media.example.org/movie.m3u8"));
        assertTrue(VodMediaPreflight.isSafePublicHttpAddress("http://media.example.org/movie.m3u8"));
        assertFalse(VodMediaPreflight.isSafePublicHttpAddress("file:///etc/passwd"));
        assertFalse(VodMediaPreflight.isSafePublicHttpAddress("http://127.0.0.1/movie.m3u8"));
        assertFalse(VodMediaPreflight.isSafePublicHttpAddress("http://localhost/movie.m3u8"));
        assertFalse(VodMediaPreflight.isSafePublicHttpAddress("http://192.168.1.8/movie.m3u8"));
        assertFalse(VodMediaPreflight.isSafePublicHttpAddress("http://169.254.1.1/latest/meta-data"));
    }

    @Test public void acceptsHlsAndDashHeaders() {
        assertTrue(VodMediaPreflight.hasRecognizableMediaSignature(
                "#EXTM3U\n#EXT-X-VERSION:3".getBytes(StandardCharsets.UTF_8)));
        assertTrue(VodMediaPreflight.hasRecognizableMediaSignature(
                "<?xml version=\"1.0\"?><MPD".getBytes(StandardCharsets.UTF_8)));
        assertTrue(VodMediaPreflight.hasRecognizableMediaSignature(
                "<mpd".getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void acceptsIsoBmffAndWebmHeaders() {
        byte[] mp4 = new byte[] {0,0,0,24,'f','t','y','p','i','s','o','m'};
        assertTrue(VodMediaPreflight.hasRecognizableMediaSignature(mp4));
        byte[] webm = new byte[] {(byte)0x1a,0x45,(byte)0xdf,(byte)0xa3,0,0};
        assertTrue(VodMediaPreflight.hasRecognizableMediaSignature(webm));
    }

    @Test public void rejectsHtmlErrorPagesAndEmptyPayloads() {
        assertFalse(VodMediaPreflight.hasRecognizableMediaSignature(
                "<html><body>File unavailable</body></html>".getBytes(StandardCharsets.UTF_8)));
        assertFalse(VodMediaPreflight.hasRecognizableMediaSignature(new byte[0]));
        assertFalse(VodMediaPreflight.hasRecognizableMediaSignature(null));
    }

    @Test public void toleratesBomAndLeadingWhitespaceForPlaylists() {
        byte[] playlist = new byte[] {(byte)0xef,(byte)0xbb,(byte)0xbf,' ','#','E','X','T','M','3','U'};
        assertTrue(VodMediaPreflight.hasRecognizableMediaSignature(playlist));
    }
}
