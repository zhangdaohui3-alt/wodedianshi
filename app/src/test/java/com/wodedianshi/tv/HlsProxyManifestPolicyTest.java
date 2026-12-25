package com.wodedianshi.tv;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class HlsProxyManifestPolicyTest {
    @Test public void detectsManifestByMimeAndUrl() {
        assertTrue(HlsProxyManifestPolicy.isManifest("application/vnd.apple.mpegurl", ""));
        assertTrue(HlsProxyManifestPolicy.isManifest("application/octet-stream", "https://cdn.test/a/master.m3u8?token=x"));
        assertFalse(HlsProxyManifestPolicy.isManifest("video/mp4", "https://cdn.test/a/video.mp4"));
    }

    @Test public void rewritesRelativeSegmentsAndNestedPlaylists() {
        String input = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nsub/low.m3u8\n#EXTINF:4,\n../seg/001.ts\n";
        String result = new String(HlsProxyManifestPolicy.rewrite(input.getBytes(StandardCharsets.UTF_8),
                "https://media.test/vod/master.m3u8?auth=1", "http://127.0.0.1:1234/vod/token"),
                StandardCharsets.UTF_8);
        assertTrue(result.contains("http://127.0.0.1:1234/vod/token?url=https%3A%2F%2Fmedia.test%2Fvod%2Fsub%2Flow.m3u8%3Fauth%3D1"));
        assertTrue(result.contains("http://127.0.0.1:1234/vod/token?url=https%3A%2F%2Fmedia.test%2Fseg%2F001.ts"));
    }

    @Test public void rewritesKeyAndMapUriAttributes() {
        String input = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"../keys/key.bin\"\n#EXT-X-MAP:URI='init.mp4'\n";
        String result = new String(HlsProxyManifestPolicy.rewrite(input.getBytes(StandardCharsets.UTF_8),
                "https://media.test/path/master.m3u8", "http://127.0.0.1:1234/vod/token"),
                StandardCharsets.UTF_8);
        assertTrue(result.contains("URI=\"http://127.0.0.1:1234/vod/token?url=https%3A%2F%2Fmedia.test%2Fkeys%2Fkey.bin\""));
        assertTrue(result.contains("URI='http://127.0.0.1:1234/vod/token?url=https%3A%2F%2Fmedia.test%2Fpath%2Finit.mp4'"));
    }

    @Test public void leavesDataAndNonHttpUrisUntouched() {
        String input = "#EXTM3U\n#EXT-X-KEY:METHOD=NONE,URI=\"data:text/plain;base64,AA==\"\nskd://license\n";
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(bytes, HlsProxyManifestPolicy.rewrite(bytes,
                "https://media.test/master.m3u8", "http://127.0.0.1:1234/vod/token"));
    }
}
