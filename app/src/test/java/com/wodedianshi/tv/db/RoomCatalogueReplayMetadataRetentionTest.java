package com.wodedianshi.tv.db;

import org.junit.Test;
import static org.junit.Assert.*;

public class RoomCatalogueReplayMetadataRetentionTest {
    @Test public void movedExistingUrlRetainsItsOwnReplayAndEpgIdentity() {
        BackupSourceEntity old = new BackupSourceEntity("channel", "https://feed.invalid/a",
                3, "[\"china\"]", "append", "https://catchup.invalid/$utc", "7",
                "playlist-a", "cctv1", "CCTV-1");
        BackupSourceEntity refreshed = RoomCatalogueWriter.refreshedSourceRow("channel",
                old.url, 0, "[\"china\"]", old);

        assertEquals(0, refreshed.priority);
        assertEquals("append", refreshed.catchup);
        assertEquals("https://catchup.invalid/$utc", refreshed.catchupSource);
        assertEquals("7", refreshed.catchupDays);
        assertEquals("playlist-a", refreshed.playlistSourceId);
        assertEquals("cctv1", refreshed.tvgId);
        assertEquals("CCTV-1", refreshed.tvgName);
    }

    @Test public void movedExistingUrlRetainsCatchupCorrectionAcrossRoomRefresh() {
        BackupSourceEntity old = new BackupSourceEntity("channel", "https://feed.invalid/a",
                3, "[\\"china\\"]", "append", "https://catchup.invalid/$utc", "7",
                "+3600", "playlist-a", "cctv1", "CCTV-1");
        BackupSourceEntity refreshed = RoomCatalogueWriter.refreshedSourceRow("channel",
                old.url, 0, "[\\"china\\"]", old);

        assertEquals(0, refreshed.priority);
        assertEquals("+3600", refreshed.catchupCorrection);
        assertEquals("playlist-a", refreshed.playlistSourceId);
        assertEquals("cctv1", refreshed.tvgId);
    }

    @Test public void newUrlDoesNotInheritMetadataFromReplacedUrl() {
        BackupSourceEntity old = new BackupSourceEntity("channel", "https://feed.invalid/old",
                0, "[]", "append", "https://catchup.invalid/$utc", "7",
                "playlist-a", "cctv1", "CCTV-1");
        BackupSourceEntity refreshed = RoomCatalogueWriter.refreshedSourceRow("channel",
                "https://feed.invalid/new", 0, "[]", old);

        assertEquals("", refreshed.catchup);
        assertEquals("", refreshed.catchupSource);
        assertEquals("", refreshed.catchupDays);
        assertEquals("", refreshed.playlistSourceId);
        assertEquals("", refreshed.tvgId);
        assertEquals("", refreshed.tvgName);
    }

    @Test public void sameUrlMetadataIsCopiedWithoutChangingNewScopeOrPriority() {
        BackupSourceEntity old = new BackupSourceEntity("channel", "https://feed.invalid/a",
                1, "[\"global\"]", "", "", "", "", "satellite-1", "卫视一套");
        BackupSourceEntity refreshed = RoomCatalogueWriter.refreshedSourceRow("channel",
                old.url, 2, "[\"china\"]", old);

        assertEquals(2, refreshed.priority);
        assertEquals("[\"china\"]", refreshed.scopesJson);
        assertEquals("satellite-1", refreshed.tvgId);
        assertEquals("卫视一套", refreshed.tvgName);
    }
}
