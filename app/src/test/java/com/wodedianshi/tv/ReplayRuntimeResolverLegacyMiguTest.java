package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;

import com.wodedianshi.tv.db.BackupSourceEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Verifies old Room rows gain only the known, exact Migu replay contract. */
@RunWith(RobolectricTestRunner.class)
public class ReplayRuntimeResolverLegacyMiguTest {
    private static final String MIGU =
            "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=923287211";

    @Test public void legacyChinaMiguRouteBecomesReplayCapableImmediately() {
        BackupSourceEntity source = new BackupSourceEntity(
                "channel-1", MIGU, 0, "[\"china\"]", "", "", "", "", "", "", "");

        RoomCatalogueWriter.SourceReplayMetadata metadata =
                ReplayRuntimeResolver.replayMetadataForExactSource(
                        source, Collections.singleton("china"));

        assertEquals("append", metadata.catchup);
        assertEquals(MiguReplayPolicy.CATCHUP_SOURCE, metadata.catchupSource);
        assertEquals("7", metadata.catchupDays);
        assertEquals("migu-program:923287211", metadata.playlistSourceId);
        assertEquals("migu:923287211", metadata.tvgId);
    }

    @Test public void doesNotPromoteGlobalOrExplicitlyDisabledRoutes() {
        BackupSourceEntity global = new BackupSourceEntity(
                "channel-1", MIGU, 0, "[\"global\"]", "", "", "", "", "", "", "");
        RoomCatalogueWriter.SourceReplayMetadata globalMetadata =
                ReplayRuntimeResolver.replayMetadataForExactSource(
                        global, Collections.singleton("global"));
        assertEquals("", globalMetadata.catchup);
        assertEquals("", globalMetadata.playlistSourceId);

        BackupSourceEntity disabled = new BackupSourceEntity(
                "channel-1", MIGU, 0, "[\"china\"]", "none", "", "", "", "", "", "");
        RoomCatalogueWriter.SourceReplayMetadata disabledMetadata =
                ReplayRuntimeResolver.replayMetadataForExactSource(
                        disabled, Collections.singleton("china"));
        assertEquals("none", disabledMetadata.catchup);
        assertEquals("", disabledMetadata.playlistSourceId);
    }
}
