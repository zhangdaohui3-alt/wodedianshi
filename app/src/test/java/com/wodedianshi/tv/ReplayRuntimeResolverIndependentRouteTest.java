package com.wodedianshi.tv;

import static org.junit.Assert.*;

import com.wodedianshi.tv.db.ReplayRouteEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Keeps feed parser and runtime replay-template admission in sync. */
@RunWith(RobolectricTestRunner.class)
public class ReplayRuntimeResolverIndependentRouteTest {
    private static ReplayRouteEntity route(String url) {
        return new ReplayRouteEntity("external-feed", "CCTV-1", "provider-cctv1",
                url, "7", "cdn", "1080", "h264", "aac",
                "1", "1", 9, 1700000000000L);
    }

    @Test public void everyAcceptedTemplateFamilyBecomesRuntimeReplayMetadata() {
        String[] templates = {
            "${utc:yyyyMMddHHmmss}", "${utcend:yyyyMMddHHmmss}",
            "${lutc:yyyyMMddHHmmss}", "${start:yyyyMMddHHmmss}",
            "${end:yyyyMMddHHmmss}", "${now:yyyyMMddHHmmss}",
            "${timestamp:yyyyMMddHHmmss}", "${(b)}", "${(e)}",
            "{utc:yyyyMMddHHmmss}", "{utcend:yyyyMMddHHmmss}",
            "{lutc:yyyyMMddHHmmss}", "{utc}", "{utcend}", "{lutc}",
            "${start}", "${end}", "${now}", "${timestamp}"
        };
        for (String token : templates) {
            RoomCatalogueWriter.SourceReplayMetadata metadata =
                    ReplayRuntimeResolver.replayMetadataForIndependentRoute(
                            route("https://archive.example/cctv1?time=" + token));
            assertNotNull("template was admitted by parser but rejected by runtime: " + token,
                    metadata);
            assertEquals("default", metadata.catchup);
            assertEquals("external-feed", metadata.playlistSourceId);
        }
    }

    @Test public void liveUrlWithoutTimeTemplateIsNotPromotedToReplay() {
        assertNull(ReplayRuntimeResolver.replayMetadataForIndependentRoute(
                route("https://archive.example/live.m3u8")));
    }
}
