package com.wodedianshi.tv;

import com.wodedianshi.tv.resilience.PlaybackHealthGate;
import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

public class ReplayPlaybackRequestTest {
    private ReplayProgrammeEligibility.Eligible eligible() {
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "cctv1", "晚间新闻", 20_000L, 110_000L, "", "epg-provider", "programme-42");
        return ReplayProgrammeEligibility.evaluate(programme,
                ReplayCapabilityPolicy.resolve("epg-provider", "cctv1", "resolver-v1", 30_000L, true),
                100_000L).eligible;
    }

    private ReplayResolutionCoordinator.Result resolved(final String providerId, final String endpoint) {
        ReplayProviderResolverRegistry registry = new ReplayProviderResolverRegistry(
                Collections.singletonList(new ReplayProviderResolverRegistry.ProviderResolver() {
                    @Override public String resolverId() { return "resolver-v1"; }
                    @Override public String resolve(ReplayRequestPolicy.Request request) { return endpoint; }
                }));
        ReplayResolutionCoordinator coordinator = new ReplayResolutionCoordinator(registry,
                () -> 100_000L);
        ReplayProgrammeEligibility.Eligible e = eligible();
        return coordinator.resolveEligible(Collections.singletonList(e),
                Collections.singletonList(new ReplayProviderFailoverPlan.Candidate(
                        providerId, 1, true, 0L)), null, 1, 5_000L, null);
    }

    @Test public void createsReplayHandoffBoundToOriginLiveGeneration() {
        ReplayProgrammeEligibility.Eligible e = eligible();
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(7L, "live:7:cctv1");
        ReplayPlaybackRequest request = ReplayPlaybackRequest.create(
                resolved("epg-provider", "https://media.example/replay/42.m3u8"), e, "晚间新闻", live);
        assertNotNull(request);
        assertEquals("epg-provider", request.providerId);
        assertEquals("programme-42", request.programmeId);
        assertEquals(20_000L, request.programmeStartMillis);
        assertEquals(110_000L, request.programmeEndMillis);
        assertEquals(70_000L, request.replayStartMillis);
        assertEquals(100_000L, request.replayEndMillis);
        assertTrue(request.belongsTo(live));
        assertFalse(request.belongsTo(new PlaybackHealthGate.SessionKey(8L, "live:8:cctv1")));
        assertFalse(request.mediaId.contains("media.example"));
    }

    @Test public void rejectsProviderMismatchAndUnsafeEndpoints() {
        ReplayProgrammeEligibility.Eligible e = eligible();
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(7L, "live:7:cctv1");
        ReplayResolutionCoordinator.Result good =
                resolved("epg-provider", "https://media.example/replay/42.m3u8");
        ReplayResolutionCoordinator.Result mismatch =
                resolved("different-provider", "https://media.example/replay/42.m3u8");
        ReplayResolutionCoordinator.Result unsafe =
                resolved("epg-provider", "file:///private/replay");
        assertNotNull(ReplayPlaybackRequest.create(good, e, "晚间新闻", live));
        assertNull(ReplayPlaybackRequest.create(mismatch, e, "晚间新闻", live));
        assertNull(ReplayPlaybackRequest.create(unsafe, e, "晚间新闻", live));
        assertNull(ReplayPlaybackRequest.create(null, e, "晚间新闻", live));
        assertNull(ReplayPlaybackRequest.create(good, e, "晚间新闻", null));
    }
}