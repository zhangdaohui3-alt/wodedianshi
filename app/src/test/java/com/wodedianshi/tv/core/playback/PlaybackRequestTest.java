package com.wodedianshi.tv.core.playback;

import com.wodedianshi.tv.core.domain.StreamSource;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackRequestTest {
    @Test public void keepsEngineNeutralSourceAndLiveMode() {
        StreamSource source = new StreamSource("primary", "https://example.com/live.m3u8", 0);
        PlaybackRequest request = new PlaybackRequest(source, "cctv1", true);
        assertSame(source, request.source());
        assertEquals("cctv1", request.mediaId());
        assertTrue(request.isLive());
    }

    @Test public void normalizesOptionalMediaId() {
        StreamSource source = new StreamSource("vod", "https://example.com/movie.mp4", 1);
        PlaybackRequest request = new PlaybackRequest(source, "  ", false);
        assertEquals("", request.mediaId());
        assertFalse(request.isLive());
    }

    @Test(expected = NullPointerException.class)
    public void rejectsMissingSource() {
        new PlaybackRequest(null, "id", true);
    }
}
