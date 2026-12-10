package com.wodedianshi.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

/**
 * Optional live probe. It verifies an HLS playlist and one media segment,
 * not merely an HTTP 2xx response with an arbitrary non-empty body.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MiguReplayUrlResolverLiveProbeTest {
    private static final int MAX_PLAYLIST_BYTES = 128 * 1024;

    @Test public void resolvesAndFetchesARecentCctv1ReplayWindowWhenEnabled() throws Exception {
        Assume.assumeTrue("Live provider probe is opt-in",
                "true".equalsIgnoreCase(System.getenv("MYTV_MIGU_LIVE_PROBE")));

        long now = System.currentTimeMillis();
        ReplayRequestPolicy.Request request = ReplayRequestPolicy.create(
                "migu-program:608807420", "migu-playurl", "room-cctv1",
                "ci-live-probe", now - 180000L, now - 60000L, now,
                7L * 24L * 60L * 60L * 1000L);
        assertTrue("Probe replay window must be valid", request.isReady());

        String replayUrl = MiguReplayUrlResolver.resolveReplayEndpoint(
                "https://cdn.miguvideo.com/live.m3u8?ProgramID=608807420",
                request, now);
        StringBuilder diagnostics = new StringBuilder();
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if ("MyTVReplay".equals(item.tag)) {
                if (diagnostics.length() > 0) diagnostics.append(" | ");
                diagnostics.append(item.msg);
            }
        }
        System.out.println("MIGU_LIVE_PROBE_DIAGNOSTICS=" + diagnostics);
        assertFalse("Migu guest playurl resolver returned no replay endpoint. " + diagnostics,
                replayUrl == null || replayUrl.trim().isEmpty());

        Playlist first = fetchPlaylist(replayUrl);
        String mediaOrVariant = first.firstUri();
        assertFalse("Migu HLS playlist contains no variant or media segment URI",
                mediaOrVariant.isEmpty());

        URL child = new URL(first.finalUrl, mediaOrVariant);
        assertHttps(child, "HLS child URL");
        String segmentUrl;
        if (first.isMaster()) {
            Playlist media = fetchPlaylist(child.toString());
            String segment = media.firstUri();
            assertFalse("Migu media playlist contains no segment URI", segment.isEmpty());
            URL segmentUri = new URL(media.finalUrl, segment);
            assertHttps(segmentUri, "media segment URL");
            segmentUrl = segmentUri.toString();
        } else {
            segmentUrl = child.toString();
        }
        assertReadableMediaSegment(segmentUrl);
    }

    private static Playlist fetchPlaylist(String value) throws Exception {
        URL requested = new URL(value);
        assertHttps(requested, "playlist URL");
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) requested.openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            connection.setRequestProperty("Accept", "application/vnd.apple.mpegurl, application/x-mpegURL, */*");
            int status = connection.getResponseCode();
            assertTrue("Migu playlist endpoint must return 2xx, got HTTP " + status,
                    status >= 200 && status < 300);
            URL finalUrl = connection.getURL();
            assertHttps(finalUrl, "redirected playlist URL");
            String body = readBounded(connection.getInputStream(), MAX_PLAYLIST_BYTES);
            assertTrue("Migu endpoint returned bytes but not an HLS playlist",
                    body.trim().startsWith("#EXTM3U"));
            return new Playlist(finalUrl, body);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void assertReadableMediaSegment(String value) throws Exception {
        URL requested = new URL(value);
        assertHttps(requested, "media segment URL");
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) requested.openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            connection.setRequestProperty("Range", "bytes=0-1023");
            int status = connection.getResponseCode();
            assertTrue("Migu media segment must return 2xx, got HTTP " + status,
                    status >= 200 && status < 300);
            assertHttps(connection.getURL(), "redirected media segment URL");
            InputStream stream = connection.getInputStream();
            try {
                byte[] sample = new byte[1024];
                assertTrue("Migu media segment returned an empty body",
                        stream.read(sample) > 0);
            } finally {
                stream.close();
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readBounded(InputStream stream, int limit) throws Exception {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > limit) throw new AssertionError("HLS playlist exceeded probe size limit");
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            stream.close();
        }
    }

    private static void assertHttps(URL url, String label) {
        assertTrue(label + " must use HTTPS", "https".equalsIgnoreCase(url.getProtocol()));
        String host = url.getHost();
        assertFalse(label + " must have a host", host == null || host.trim().isEmpty());
        assertFalse(label + " must not target a local host",
                "localhost".equalsIgnoreCase(host) || host.endsWith(".localhost")
                        || host.endsWith(".local"));
    }

    private static final class Playlist {
        final URL finalUrl;
        final String body;

        Playlist(URL finalUrl, String body) {
            this.finalUrl = finalUrl;
            this.body = body;
        }

        boolean isMaster() {
            return body.contains("#EXT-X-STREAM-INF");
        }

        String firstUri() {
            String[] lines = body.split("\\r?\\n");
            boolean expectUri = false;
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    expectUri = true;
                    continue;
                }
                if (line.startsWith("#EXTINF")) {
                    expectUri = true;
                    continue;
                }
                if (line.startsWith("#")) continue;
                if (expectUri || !line.startsWith("#")) return line;
            }
            return "";
        }
    }
}
