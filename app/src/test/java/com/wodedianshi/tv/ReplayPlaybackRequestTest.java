package com.wodedianshi.tv;

import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayPlaybackRequestTest {
    private ReplayProgrammeCatalog.Programme programme() {
        long now=System.currentTimeMillis();
        EpgProgrammeEntity row=new EpgProgrammeEntity("feed","room-channel-1","cctv-1",
                now-3600000L,now-1800000L,"新闻联播","",now);
        RoomCatalogueWriter.SourceReplayMetadata metadata=
                new RoomCatalogueWriter.SourceReplayMetadata("shift","","7","playlist-1",
                        "cctv-1","CCTV-1");
        ReplayProgrammeCatalog.SourceRoute route=new ReplayProgrammeCatalog.SourceRoute(
                "https://live.example/cctv1.m3u8",Collections.singleton("china"),metadata);
        return ReplayProgrammeCatalog.resolveRows("room-channel-1",
                Collections.singletonList(row),Collections.singletonList(route),now).get(0);
    }

    private ReplayPlaybackRequest request() {
        long now=System.currentTimeMillis();
        EpgProgrammeEntity row=new EpgProgrammeEntity("feed","room-channel-1","cctv-1",
                now-3600000L,now-1800000L,"新闻联播","",now);
        RoomCatalogueWriter.SourceReplayMetadata metadata=
                new RoomCatalogueWriter.SourceReplayMetadata("shift","","7","playlist-1",
                        "cctv-1","CCTV-1");
        ReplayProgrammeCatalog.SourceRoute route=new ReplayProgrammeCatalog.SourceRoute(
                "https://live.example/cctv1.m3u8",Collections.singleton("china"),metadata);
        List<ReplayProgrammeCatalog.Programme> programmes=ReplayProgrammeCatalog.resolveRows(
                "room-channel-1",Collections.singletonList(row),Collections.singletonList(route),now);
        assertEquals(1,programmes.size());
        ReplayProgrammeCatalog.Programme programme=programmes.get(0);
        return ReplayPlaybackRequest.create(programme,programme.routes.get(0),
                "room-channel-1","cctv-1","live:12:0",
                "https://live.example/cctv1.m3u8","playlist-1","playlist-1",12L);
    }

    @Test public void capturesExactOriginAndBuildsNewReplayIdentity() {
        ReplayPlaybackRequest request=request();
        assertNotNull(request);
        assertTrue(request.stillMatchesLive(12L,"live:12:0","room-channel-1",
                "https://live.example/cctv1.m3u8","cctv-1"));
        assertEquals("replay:13:"+request.programmeStartMillis+":"+request.programmeEndMillis,
                request.mediaIdForGeneration(13L));
    }

    @Test public void rejectsChangedLiveSessionOrRoute() {
        ReplayPlaybackRequest request=request();
        assertFalse(request.stillMatchesLive(13L,"live:12:0","room-channel-1",
                "https://live.example/cctv1.m3u8","cctv-1"));
        assertFalse(request.stillMatchesLive(12L,"live:12:0","room-channel-1",
                "https://other.example/cctv1.m3u8","cctv-1"));
        assertFalse(request.stillMatchesLive(12L,"live:12:0","room-channel-2",
                "https://live.example/cctv1.m3u8","cctv-1"));
    }

    @Test public void rejectsMismatchedCandidateOwnershipAndEpgIdentity() {
        long now=System.currentTimeMillis();
        EpgProgrammeEntity row=new EpgProgrammeEntity("feed","room-channel-1","cctv-1",
                now-3600000L,now-1800000L,"新闻联播","",now);
        RoomCatalogueWriter.SourceReplayMetadata metadata=
                new RoomCatalogueWriter.SourceReplayMetadata("shift","","7","playlist-1",
                        "cctv-1","CCTV-1");
        ReplayProgrammeCatalog.SourceRoute source=new ReplayProgrammeCatalog.SourceRoute(
                "https://live.example/cctv1.m3u8",Collections.singleton("china"),metadata);
        ReplayProgrammeCatalog.Programme programme=ReplayProgrammeCatalog.resolveRows(
                "room-channel-1",Collections.singletonList(row),Collections.singletonList(source),now).get(0);
        ReplayProgrammeCandidatePolicy.Candidate route=programme.routes.get(0);
        assertNull(ReplayPlaybackRequest.create(programme,route,"room-channel-1","cctv-1",
                "live:12:0","https://live.example/cctv1.m3u8","other-playlist","playlist-1",12L));
        assertNull(ReplayPlaybackRequest.create(programme,route,"room-channel-1","cctv-10",
                "live:12:0","https://live.example/cctv1.m3u8","playlist-1","playlist-1",12L));
    }

    @Test public void keepsReplayRouteIdentitySeparateFromLiveRestoreIdentity() {
        ReplayProgrammeCatalog.Programme programme=programme();
        ReplayPlaybackRequest request=ReplayPlaybackRequest.create(programme,
                programme.routes.get(0),"room-channel-1","cctv-1","cctv-1-live",
                "live:12:0","https://live.example/cctv1.m3u8",
                "playlist-1","original-live-playlist",12L);
        assertNotNull(request);
        assertEquals("playlist-1",request.replayPlaylistSourceId);
        assertEquals("cctv-1-live",request.originLiveTvgId);
        assertEquals("original-live-playlist",request.originPlaylistSourceId);
        assertEquals("cctv-1-live",request.restoreSnapshot(13L).tvgId);
        assertEquals("original-live-playlist",request.restoreSnapshot(13L).playlistSourceId);
        assertTrue(request.stillMatchesLive(12L,"live:12:0","room-channel-1",
                "https://live.example/cctv1.m3u8","cctv-1-live"));
        assertFalse(request.stillMatchesLive(12L,"live:12:0","room-channel-1",
                "https://live.example/cctv1.m3u8","cctv-1"));
    }

    @Test public void acceptsExactLiveRestoreWhenOptionalPlaylistMetadataIsAbsent() {
        ReplayProgrammeCatalog.Programme programme=programme();
        ReplayPlaybackRequest request=ReplayPlaybackRequest.create(programme,
                programme.routes.get(0),"room-channel-1","cctv-1","cctv-1-live",
                "live:12:0","https://live.example/cctv1.m3u8",
                "playlist-1","",12L);
        assertNotNull(request);
        assertTrue(request.stillMatchesLive(12L,"live:12:0","room-channel-1",
                "https://live.example/cctv1.m3u8","cctv-1-live"));
        assertEquals("",request.originPlaylistSourceId);
    }

    @Test public void separatesReplayTargetFromDifferentOriginalLiveChannel() {
        ReplayProgrammeCatalog.Programme programme=programme();
        ReplayPlaybackRequest request=ReplayPlaybackRequest.create(programme,
                programme.routes.get(0),"room-channel-1","room-channel-live",
                "cctv-1","live-cctv-5","live:22:0",
                "https://live.example/cctv5.m3u8","playlist-1","playlist-live",22L);
        assertNotNull(request);
        assertEquals("room-channel-1",request.canonicalChannelId);
        assertEquals("room-channel-live",request.originLiveCanonicalChannelId);
        assertTrue(request.stillMatchesLive(22L,"live:22:0","room-channel-live",
                "https://live.example/cctv5.m3u8","live-cctv-5"));
        assertFalse(request.stillMatchesLive(22L,"live:22:0","room-channel-1",
                "https://live.example/cctv5.m3u8","live-cctv-5"));
        assertEquals("room-channel-live",request.restoreSnapshot(23L).canonicalChannelId);
    }

    @Test public void retryIdentityPreservesEpgProviderIdentityAndProgrammeWindow() {
        ReplayPlaybackRequest original=request();
        ReplayProgrammeCatalog.Programme retry=ReplayProgrammeCatalog.retryIdentity(original);
        assertNotNull(retry);
        assertEquals(original.tvgId,retry.providerChannelId);
        assertEquals(original.title,retry.title);
        assertEquals(original.programmeStartMillis,retry.startMillis);
        assertEquals(original.programmeEndMillis,retry.endMillis);
        assertTrue(retry.routes.isEmpty());
    }

    @Test public void acceptsProviderReplayForChannelWithoutCanonicalTvgId() {
        ReplayProgrammeCatalog.Programme programme=programme();
        ReplayPlaybackRequest request=ReplayPlaybackRequest.create(programme,
                programme.routes.get(0),"room-channel-1","cctv-1","",
                "live:12:0","https://live.example/cctv1.m3u8",
                "playlist-1","original-live-playlist",12L);
        assertNotNull(request);
        assertEquals("",request.originLiveTvgId);
        assertTrue(request.stillMatchesLive(12L,"live:12:0","room-channel-1",
                "https://live.example/cctv1.m3u8",""));
        com.wodedianshi.domain.recovery.ReplayLiveRestorePolicy.Snapshot snapshot=
                request.restoreSnapshot(13L);
        assertTrue(snapshot.hasRestorableIdentity());
        assertTrue(com.wodedianshi.domain.recovery.ReplayLiveRestorePolicy.canRestore(
                snapshot,13L,request.mediaIdForGeneration(13L),
                request.mediaIdForGeneration(13L),"",
                "https://live.example/cctv1.m3u8","room-channel-1","original-live-playlist"));
    }

    @Test public void acceptsExplicitCatchupCorrectionWithoutLosingOriginalProgrammeIdentity() {
        long now = System.currentTimeMillis();
        long start = now - 3_600_000L;
        long end = now - 1_800_000L;
        EpgProgrammeEntity row = new EpgProgrammeEntity("feed", "room-channel-1",
                "cctv-1", start, end, "新闻联播", "", now);
        RoomCatalogueWriter.SourceReplayMetadata metadata =
                new RoomCatalogueWriter.SourceReplayMetadata("shift", "", "7", "1.0",
                        "playlist-corrected", "cctv-1", "CCTV-1");
        ReplayProgrammeCatalog.SourceRoute source = new ReplayProgrammeCatalog.SourceRoute(
                "https://live.example/cctv1.m3u8",
                Collections.singleton("china"), metadata);
        ReplayProgrammeCatalog.Programme programme = ReplayProgrammeCatalog.resolveRows(
                "room-channel-1", Collections.singletonList(row),
                Collections.singletonList(source), now).get(0);
        ReplayProgrammeCandidatePolicy.Candidate route = programme.routes.get(0);
        assertTrue(route.isReady());
        assertEquals(start + 3_600_000L, route.request.programmeStartMillis);
        assertEquals(end + 3_600_000L, route.request.programmeEndMillis);

        ReplayPlaybackRequest request = ReplayPlaybackRequest.create(programme, route,
                "room-channel-1", "cctv-1", "live:12:0",
                "https://live.example/cctv1.m3u8", "playlist-corrected",
                "playlist-corrected", 12L);
        assertNotNull(request);
        assertEquals(start, request.programmeStartMillis);
        assertEquals(end, request.programmeEndMillis);
    }

    @Test public void refusesToReuseLiveGeneration() {
        ReplayPlaybackRequest request=request();
        try {
            request.mediaIdForGeneration(12L);
            fail("replay must use a newer generation");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
