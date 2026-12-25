package com.fongmi.android.tv.player.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class MediaItemFactoryMimeTest {

    @Test
    public void shortMp4LabelBecomesProgressiveVideoMime() {
        assertEquals("video/mp4", MediaItemFactory.normalizeMimeType("mp4"));
        assertEquals("video/mp4", MediaItemFactory.normalizeMimeType(" M4V "));
    }

    @Test
    public void manifestLabelsBecomeMedia3MimeTypes() {
        assertEquals("application/x-mpegURL", MediaItemFactory.normalizeMimeType("m3u8"));
        assertEquals("application/dash+xml", MediaItemFactory.normalizeMimeType("dash"));
        assertEquals("video/mp2t", MediaItemFactory.normalizeMimeType("mpegts"));
    }

    @Test
    public void unknownShortLabelsLeaveExtractorSniffingAvailable() {
        assertNull(MediaItemFactory.normalizeMimeType("auto"));
        assertNull(MediaItemFactory.normalizeMimeType("unknown-format"));
        assertNull(MediaItemFactory.normalizeMimeType(null));
    }

    @Test
    public void explicitMimeTypesArePreserved() {
        assertEquals("video/mp4", MediaItemFactory.normalizeMimeType("video/mp4"));
        assertEquals("application/vnd.example.custom", MediaItemFactory.normalizeMimeType("application/vnd.example.custom"));
    }
}
