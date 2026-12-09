package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.util.Arrays;
import org.junit.Test;

/** Pure-Java guard for preserving M3U replay metadata on discovery candidates. */
public class ReplaySourceMetadataFlowTest {
    @Test public void manualImportOwnerIsStableAndDoesNotExposePlaylistCredentials() {
        String identity = "https://feed.example/list.m3u?token=private-secret";
        String first = MainActivity.importedPlaylistSourceId(identity, "#EXTM3U");
        String second = MainActivity.importedPlaylistSourceId(identity, "#EXTM3U");
        String other = MainActivity.importedPlaylistSourceId(
                "https://feed.example/other.m3u?token=private-secret", "#EXTM3U");

        assertEquals(first, second);
        assertFalse(first.contains("private-secret"));
        assertFalse(first.contains("feed.example"));
        assertTrue(first.startsWith("import-"));
        org.junit.Assert.assertNotEquals(first, other);
    }

    @Test public void manualM3uCatchupCorrectionSurvivesIntoRoomReplayMetadata() {
        String playlist = "#EXTM3U\\n"
                + "#EXTINF:-1 tvg-id=\\"cctv1\\" tvg-name=\\"CCTV-1\\" "
                + "catchup=\\"append\\" catchup-source=\\"https://replay.example/$utc.m3u8\\" "
                + "catchup-days=\\"7\\" catchup-correction=\\"+3600\\",CCTV-1\\n"
                + "https://live.example/cctv1.m3u8\\n";
        final PlaylistParser.ChannelSource[] parsed = new PlaylistParser.ChannelSource[1];
        assertEquals(1, PlaylistParser.parseEach(playlist, 4, entry -> parsed[0] = entry));
        assertNotNull(parsed[0]);

        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata metadata =
                MainActivity.replayMetadataFromPlaylistEntry(parsed[0], "import-owner-123");

        assertEquals("append", metadata.catchup);
        assertEquals("https://replay.example/$utc.m3u8", metadata.catchupSource);
        assertEquals("7", metadata.catchupDays);
        assertEquals("+3600", metadata.catchupCorrection);
        assertEquals("import-owner-123", metadata.playlistSourceId);
        assertEquals("cctv1", metadata.tvgId);
        assertEquals("CCTV-1", metadata.tvgName);
    }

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
