package com.wodedianshi.tv;

import static org.junit.Assert.*;

import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.Collections;
import org.junit.Test;

/** Verifies the independent Yangshipin route joins only to exact CCTV EPG identity. */
public class YangshipinReplayIntegrationPolicyTest {
    @Test public void mappedCctvChannelCreatesProviderOwnedReplayMetadata() {
        ChannelEntity channel = new ChannelEntity("cctv1", "CCTV1",
                "CCTV-1 综合", "https://live.example/cctv1.m3u8", "央视",
                "cat", "CCTV1", "CCTV1", "{\"china\":true}", 0, 1);

        RoomCatalogueWriter.SourceReplayMetadata metadata =
                ReplayRuntimeResolver.replayMetadataForYangshipinChannel(channel);

        assertNotNull(metadata);
        assertEquals("yangshipin", metadata.catchup);
        assertEquals("7", metadata.catchupDays);
        assertEquals("yangshipin:cctv1", metadata.playlistSourceId);
        assertEquals("CCTV1", metadata.tvgId);
    }

    @Test public void independentCctvRouteDoesNotRequireLiveChannelChinaScopeTag() {
        ChannelEntity channel = new ChannelEntity("cctv1", "CCTV1",
                "CCTV-1 综合", "https://live.example/cctv1.m3u8", "央视",
                "cat", "CCTV1", "CCTV1", "", 0, 1);

        ReplayProgrammeCatalog.SourceRoute route =
                ReplayRuntimeResolver.yangshipinRouteForChannel(channel);

        assertNotNull(route);
        assertEquals(Collections.singleton("china"), route.scopes);
        assertEquals("yangshipin", route.replay.catchup);
        assertEquals("yangshipin:cctv1", route.replay.playlistSourceId);
    }

    @Test public void independentCctvRouteStillRejectsConflictingChannelIdentity() {
        ChannelEntity channel = new ChannelEntity("cctv1", "CCTV1",
                "CCTV-1 综合", "https://live.example/cctv1.m3u8", "央视",
                "cat", "CCTV1", "CCTV10", "", 0, 1);

        assertNull(ReplayRuntimeResolver.yangshipinRouteForChannel(channel));
    }

    @Test public void candidateUsesInternalMarkerAndExactEpgProviderIdentity() {
        ChannelEntity channel = new ChannelEntity("cctv1", "CCTV1",
                "CCTV-1 综合", "https://live.example/cctv1.m3u8", "央视",
                "cat", "CCTV1", "CCTV1", "{\"china\":true}", 0, 1);
        RoomCatalogueWriter.SourceReplayMetadata metadata =
                ReplayRuntimeResolver.replayMetadataForYangshipinChannel(channel);
        long now = 1700000000000L;
        EpgProgrammeEntity programme = new EpgProgrammeEntity(
                "cntv", "cctv1", "CCTV1", now - 3600000L,
                now - 1800000L, "新闻联播", "", now);

        ReplayProgrammeCandidatePolicy.Candidate candidate =
                ReplayProgrammeCandidatePolicy.resolve("cctv1",
                        "https://www.yangshipin.cn/", Collections.singleton("china"),
                        metadata, programme, now);

        assertTrue(candidate.isReady());
        assertEquals("yangshipin://cctv1", candidate.endpoint);
        assertEquals("yangshipin", candidate.request.resolverId);
        assertTrue(YangshipinReplayChannelPolicy.isRouteMarker(
                candidate.endpoint, candidate.request.providerId));
    }

    @Test public void mismatchedEpgIdentityCannotUseYangshipinRoute() {
        ChannelEntity channel = new ChannelEntity("cctv1", "CCTV1",
                "CCTV-1 综合", "https://live.example/cctv1.m3u8", "央视",
                "cat", "CCTV1", "CCTV1", "{\"china\":true}", 0, 1);
        RoomCatalogueWriter.SourceReplayMetadata metadata =
                ReplayRuntimeResolver.replayMetadataForYangshipinChannel(channel);
        long now = 1700000000000L;
        EpgProgrammeEntity programme = new EpgProgrammeEntity(
                "cntv", "cctv1", "CCTV-13", now - 3600000L,
                now - 1800000L, "新闻联播", "", now);

        ReplayProgrammeCandidatePolicy.Candidate candidate =
                ReplayProgrammeCandidatePolicy.resolve("cctv1",
                        "https://www.yangshipin.cn/", Collections.singleton("china"),
                        metadata, programme, now);

        assertFalse(candidate.isReady());
        assertEquals(ReplayProgrammeCandidatePolicy.Status.EPG_ID_MISMATCH,
                candidate.status);
    }

    @Test public void compactChineseSuffixStillResolvesExactCctvIdentity() {
        assertEquals("cctv9", YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV9纪录", "").channelKey);
        assertEquals("cctv5plus", YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV5+体育赛事", "").channelKey);
        assertNull(YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV1HD", ""));
    }

    @Test public void rejectsConflictingChannelNameAndTvgNameIdentities() {
        assertNull(YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV-1 综合", "CCTV-10 科教"));
        assertNull(YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV-13 新闻", "CCTV-5 体育"));
        assertEquals("cctv1", YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV-1 综合", "CCTV1").channelKey);
        assertEquals("cctv10", YangshipinReplayChannelPolicy.forChannelLabel(
                "", "CCTV-10 科教").channelKey);
    }

    @Test public void channelsWithoutVerifiedJceTimeshiftDoNotAdvertiseReplay() {
        for (String channel : new String[] { "cctv11", "cctv12", "cctv14", "cctv15",
                "cctv16", "cctv16_4k", "cctv17", "cctv4k" }) {
            assertNull(channel, YangshipinReplayChannelPolicy.forChannelKey(channel));
            assertEquals(channel, "", YangshipinReplayChannelPolicy.providerIdForChannelKey(channel));
        }
        assertNotNull(YangshipinReplayChannelPolicy.forChannelKey("cctv13"));
        assertNotNull(YangshipinReplayChannelPolicy.forChannelKey("cctv8k"));
    }

    @Test public void unknownChannelNeverGetsYangshipinProviderIdentity() {
        assertEquals("", YangshipinReplayChannelPolicy.providerIdForChannelKey("CCTV-99"));
        assertEquals("", YangshipinReplayChannelPolicy.channelKeyFromProviderId("yangshipin:unknown"));
    } 
    @Test public void replayCatalogExposesYangshipinAndKeepsItsInternalMarkerOutOfPlaybackUrls() {
        ChannelEntity channel = new ChannelEntity("cctv1", "CCTV1",
                "CCTV-1 综合", "https://live.example/cctv1.m3u8", "央视",
                "cat", "CCTV1", "CCTV1", "{\\\"china\\\":true}", 0, 1);
        RoomCatalogueWriter.SourceReplayMetadata metadata =
                ReplayRuntimeResolver.replayMetadataForYangshipinChannel(channel);
        long now = 1700000000000L;
        EpgProgrammeEntity programme = new EpgProgrammeEntity(
                "yangshipin-cntv-feed", "cctv1", "CCTV1", now - 3600000L,
                now - 1800000L, "新闻联播", "", now);
        ReplayProgrammeCatalog.SourceRoute route = new ReplayProgrammeCatalog.SourceRoute(
                "https://www.yangshipin.cn/", Collections.singleton("china"), metadata, 1);

        java.util.List<ReplayProgrammeCatalog.Programme> programmes =
                ReplayProgrammeCatalog.resolveRows("cctv1",
                        Collections.singletonList(programme),
                        Collections.singletonList(route), now);

        assertEquals(1, programmes.size());
        assertEquals(1, programmes.get(0).routes.size());
        ReplayProgrammeCandidatePolicy.Candidate candidate = programmes.get(0).routes.get(0);
        assertTrue(candidate.isReady());
        assertEquals("yangshipin:cctv1", candidate.request.providerId);
        assertEquals("yangshipin://cctv1", candidate.endpoint);
        assertFalse(candidate.endpoint.startsWith("http"));
    }

}

