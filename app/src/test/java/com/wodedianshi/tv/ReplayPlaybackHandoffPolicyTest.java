package com.wodedianshi.tv;

import com.wodedianshi.tv.resilience.PlaybackHealthGate;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayPlaybackHandoffPolicyTest {
    private ReplayPlaybackRequest request(PlaybackHealthGate.SessionKey live) {
        return request(live, true);
    }

    private ReplayPlaybackRequest request(PlaybackHealthGate.SessionKey live, boolean captureOrigin) {
        final long now = 100_000L;
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "channel-1", "Programme", 20_000L, 90_000L, "",
                "epg-provider", "programme-1");
        ReplayCapabilityPolicy.Capability capability = ReplayCapabilityPolicy.resolve(
                "epg-provider", "channel-1", "resolver-a", 100_000L, true);
        ReplayProgrammeEligibility.Eligible eligible =
                ReplayProgrammeEligibility.evaluate(programme, capability, now).eligible;
        ReplayProviderResolverRegistry registry = new ReplayProviderResolverRegistry(
                java.util.Collections.singletonList(new ReplayProviderResolverRegistry.ProviderResolver() {
                    @Override public String resolverId() { return "resolver-a"; }
                    @Override public String resolve(ReplayRequestPolicy.Request request) {
                        return "https://media.example/replay.m3u8";
                    }
                }));
        ReplayResolutionCoordinator coordinator = new ReplayResolutionCoordinator(
                registry, () -> now);
        ReplayResolutionCoordinator.Result resolved = coordinator.resolveEligible(
                java.util.Collections.singletonList(eligible),
                java.util.Collections.singletonList(
                        new ReplayProviderFailoverPlan.Candidate("epg-provider", 1, true, 0L)),
                null, 1, 5_000L, null);
        assertTrue(resolved.isResolved());
        return ReplayPlaybackRequest.create(resolved, eligible, "Programme", live,
                captureOrigin ? "live-channel-key:7" : "",
                captureOrigin ? "playlist-source:exact-7" : "");
    }

    private PlaybackHealthGate.SessionKey replay(ReplayPlaybackRequest request, long generation) {
        return new PlaybackHealthGate.SessionKey(generation, request.mediaId);
    }

    @Test public void startRequiresExactLiveSessionAndConfirmedRelease() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(10, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        assertNotNull(request);
        assertTrue(ReplayPlaybackHandoffPolicy.mayStart(request, live, true, true, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live, false, true, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live, true, false, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request,
                new PlaybackHealthGate.SessionKey(11, "live:channel-2"), true, true, true, false));
    }

    @Test public void startRejectsStoppedActivityAndPlaybackLocks() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(20, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live, true, true, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live, true, true, true, true));
    }

    @Test public void restoreRequiresSameReplaySessionAndConfirmedRelease() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(30, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        PlaybackHealthGate.SessionKey replay = replay(request, 31);
        assertTrue(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, "live-channel-key:7", "playlist-source:exact-7", true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                false, "live-channel-key:7", "playlist-source:exact-7", true, false));
    }

    @Test public void restoreRequiresExactOriginChannelAndSource() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(35, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        PlaybackHealthGate.SessionKey replay = replay(request, 36);
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, "live-channel-key:8", "playlist-source:exact-7", true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, "live-channel-key:7", "playlist-source:changed", true, false));
    }

    @Test public void restoreNeverRevivesSupersededPlaybackOrUnavailableOrigin() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(40, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        PlaybackHealthGate.SessionKey replay = replay(request, 41);
        PlaybackHealthGate.SessionKey newer = new PlaybackHealthGate.SessionKey(42, "live:channel-2");
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, newer, replay,
                true, "live-channel-key:7", "playlist-source:exact-7", true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, "", "", true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, "live-channel-key:7", "playlist-source:exact-7", false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, "live-channel-key:7", "playlist-source:exact-7", true, true));
    }

    @Test public void legacyRequestWithoutOriginRouteCannotRestoreLive() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(60, "live:channel-1");
        ReplayPlaybackRequest request = request(live, false);
        PlaybackHealthGate.SessionKey replay = replay(request, 61);
        assertFalse(request.hasRestorableOrigin());
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, "live-channel-key:7", "playlist-source:exact-7", true, false));
    }

}
