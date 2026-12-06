package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

/** Pure-Java guard for preserving M3U replay metadata on discovery candidates. */
public class ReplaySourceMetadataFlowTest {
    @Test public void discoveryEntryRetainsReplayAttributesAndFeedIdentity() {
        String feed = SourceDiscoveryFeedCatalog.feeds()[0];
        String sourceId = SourceDiscoveryFeedCatalog.sourceId(feed);
        SourceUpdateWorker.Entry entry = new SourceUpdateWorker.Entry(
                "CCTV-1", "https://example.test/live.m3u8", "央视频道", false, "china",
                "cctv1", "CCTV-1", "append",
                "https://replay.example/{utc}.m3u8", "7", sourceId);

        assertEquals("append", entry.catchup);
        assertEquals("https://replay.example/{utc}.m3u8", entry.catchupSource);
        assertEquals("7", entry.catchupDays);
        assertEquals(sourceId, entry.playlistSourceId);
        assertTrue(entry.exactRecordFields().containsAll(Arrays.asList(
                "append", "https://replay.example/{utc}.m3u8", "7", sourceId)));
    }
}
