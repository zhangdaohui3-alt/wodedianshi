package com.wodedianshi.tv.core.domain;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class TvChannelTest {
    @Test public void channelNormalizesIdentityAndOrdersSourcesByPriority() {
        TvChannel channel = new TvChannel(ChannelId.of(" CCTV-1 "), " CCTV-1 ", "CN-BJ",
                Arrays.asList(
                        new StreamSource("backup", "https://backup.example/live.m3u8", 2),
                        new StreamSource("primary", "https://primary.example/live.m3u8", 0)));
        assertEquals("cctv-1", channel.id().value());
        assertEquals("primary", channel.sources().get(0).id());
        try {
            channel.sources().clear();
            fail("source list must be immutable");
        } catch (UnsupportedOperationException expected) { }
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsDuplicateCanonicalSourceUrls() {
        new TvChannel(ChannelId.of("cctv-1"), "CCTV-1", "CN",
                Arrays.asList(
                        new StreamSource("a", "https://example.com/live.m3u8", 0),
                        new StreamSource("b", "https://EXAMPLE.com:443/live.m3u8", 1)));
    }
}
