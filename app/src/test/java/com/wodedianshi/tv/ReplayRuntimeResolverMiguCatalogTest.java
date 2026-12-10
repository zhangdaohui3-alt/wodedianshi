package com.wodedianshi.tv;

import static org.junit.Assert.*;
import com.wodedianshi.tv.db.ReplayRouteEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import org.junit.Test;

public class ReplayRuntimeResolverMiguCatalogTest {
    @Test public void exactMiguCatalogueRouteGetsTheMiguCatchupContract() {
        ReplayRouteEntity route = new ReplayRouteEntity(
                MiguReplayCatalogProvider.FEED_ID, "CCTV1", "CCTV1",
                "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=608807420",
                "7", "央视", "", "", "", "1", "1", 100, 1700000000000L);

        RoomCatalogueWriter.SourceReplayMetadata metadata =
                ReplayRuntimeResolver.replayMetadataForIndependentRoute(route);

        assertNotNull(metadata);
        assertEquals("append", metadata.catchup);
        assertEquals(MiguReplayPolicy.CATCHUP_SOURCE, metadata.catchupSource);
        assertEquals("7", metadata.catchupDays);
        assertEquals(MiguReplayCatalogProvider.FEED_ID, metadata.playlistSourceId);
        assertEquals("CCTV1", metadata.tvgId);
        assertTrue(MiguReplayPolicy.isMiguReplayRoute(route.sourceUrl, metadata));
    }

    @Test public void miguCatalogueFeedDoesNotPromoteLookalikeOrUnverifiedHosts() {
        ReplayRouteEntity lookalike = new ReplayRouteEntity(
                MiguReplayCatalogProvider.FEED_ID, "CCTV1", "CCTV1",
                "https://miguvideo.com.attacker.example/live.m3u8?ProgramID=608807420",
                "7", "央视", "", "", "", "1", "1", 100, 1700000000000L);
        assertNull(ReplayRuntimeResolver.replayMetadataForIndependentRoute(lookalike));

        ReplayRouteEntity genericWithoutTemplate = new ReplayRouteEntity(
                "external-feed", "CCTV1", "CCTV1",
                "https://archive.example/cctv1.m3u8", "7",
                "archive", "", "", "", "", "1", 80, 1700000000000L);
        assertNull(ReplayRuntimeResolver.replayMetadataForIndependentRoute(genericWithoutTemplate));
    }

    @Test public void genericIndependentRoutesStillRequireExplicitTimeTemplate() {
        String template = "https://archive.example/cctv1?start=${utc:yyyyMMddHHmmss}&end=${utcend:yyyyMMddHHmmss}";
        ReplayRouteEntity route = new ReplayRouteEntity(
                "external-feed", "CCTV1", "CCTV1", template, "7",
                "archive", "", "", "", "", "1", 80, 1700000000000L);
        RoomCatalogueWriter.SourceReplayMetadata metadata =
                ReplayRuntimeResolver.replayMetadataForIndependentRoute(route);
        assertNotNull(metadata);
        assertEquals("default", metadata.catchup);
        assertEquals(template, metadata.catchupSource);
        assertEquals("external-feed", metadata.playlistSourceId);
    }
}
