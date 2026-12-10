package com.wodedianshi.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

/** Optional non-blocking CI probe of the production guest Migu resolver and returned replay URL. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MiguReplayUrlResolverLiveProbeTest {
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

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(replayUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            connection.setRequestProperty("Range", "bytes=0-1023");
            int status = connection.getResponseCode();
            assertTrue("Migu replay media endpoint must return 2xx, got HTTP " + status,
                    status >= 200 && status < 300);
            InputStream stream = connection.getInputStream();
            try {
                byte[] sample = new byte[1024];
                assertTrue("Migu replay endpoint returned an empty body",
                        stream.read(sample) > 0);
            } finally {
                stream.close();
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
