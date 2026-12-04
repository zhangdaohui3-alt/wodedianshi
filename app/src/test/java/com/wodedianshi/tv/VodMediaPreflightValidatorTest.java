package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodMediaPreflightValidatorTest {
    @Test public void acceptsRecognizableHlsPlaylist() {
        byte[] body = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\nsegment.ts\n"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.m3u8", "application/vnd.apple.mpegurl", body));
    }

    @Test public void rejectsHlsPlaylistWithoutSegmentOrVariantReference() {
        byte[] body = "#EXTM3U\\n#EXTINF:6.0,\\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.m3u8", "application/vnd.apple.mpegurl", body));
    }
    @Test public void rejectsHtmlErrorPageEvenWhenUrlLooksLikeVideo() {
        byte[] body = "<html><body>Access denied</body></html>"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.mp4", "text/html", body));
    }

    @Test public void acceptsMp4OnlyWithFtypContainerHeader() {
        byte[] valid = new byte[] {0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] invalid = "not a media file".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.mp4", "video/mp4", valid));
        assertFalse(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.mp4", "video/mp4", invalid));
    }

    @Test public void acceptsWebmEbmlHeaderAndDashManifest() {
        byte[] webm = new byte[] {(byte)0x1a, (byte)0x45, (byte)0xdf, (byte)0xa3, 0, 0};
        assertTrue(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.webm", "video/webm", webm));
        byte[] dash = "<MPD><Period/></MPD>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.mpd", "application/dash+xml", dash));
    }

    @Test public void rejectsEmptyAndUnrecognizedBodies() {
        assertFalse(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/movie.m3u8", "application/octet-stream", new byte[0]));
        assertFalse(VodMediaPreflightValidator.isPlausibleMediaResponse(
                "https://cdn.example/file.bin", "application/octet-stream", new byte[] {1, 2, 3}));
    }
}
