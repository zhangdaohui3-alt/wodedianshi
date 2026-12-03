package com.wodedianshi.tv;

import com.wodedianshi.tv.resilience.PlaybackHealthGate;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayPlaybackHandoffPolicyTest {
    private ReplayPlaybackRequest request(PlaybackHealthGate.SessionKey live) {
        ReplayProgrammeEligibility.Eligible eligible =
                new ReplayProgrammeEligibility.Eligible("epg-provider", "channel-1",
                        "programme-1", "canonical-1", 1_000L, 2_000L,
                        1_000L, 2_000L, 86_400_000L, "m3u-catchup-template");
        ReplayResolutionCoordinator.Result resolved =
                ReplayResolutionCoordinatorTestFixtures.resolved("epg-provider",
                        "https://media.example/replay.m3u8");
        return ReplayPlaybackRequest.create(resolved, eligible, "Programme", live);
    }

    @Test public void startRequiresExactLiveSessionAndConfirmedRelease() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(10, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        assertTrue(ReplayPlaybackHandoffPolicy.mayStart(request, live,
                true, true, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live,
                false, true, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live,
                true, false, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request,
                new PlaybackHealthGate.SessionKey(11, "live:channel-2"),
                true, true, true, false));
    }

    @Test public void startRejectsStoppedActivityAndPlaybackLocks() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(20, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live,
                true, true, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live,
                true, true, true, true));
    }

    @Test public void restoreRequiresSameReplaySessionAndConfirmedRelease() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(30, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        PlaybackHealthGate.SessionKey replay =
                new PlaybackHealthGate.SessionKey(31, request.mediaId);
        assertTrue(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, true, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                false, true, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, false, true, false));
    }

    @Test public void restoreNeverRevivesSupersededPlaybackOrUnavailableOrigin() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(40, "live:channel-1");
        ReplayPlaybackRequest request = request(live);
        PlaybackHealthGate.SessionKey replay =
                new PlaybackHealthGate.SessionKey(41, request.mediaId);
        PlaybackHealthGate.SessionKey newer =
                new PlaybackHealthGate.SessionKey(42, "live:channel-2");
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, newer, replay,
                true, true, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, false, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, true, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, replay, replay,
                true, true, true, true));
    }
}
