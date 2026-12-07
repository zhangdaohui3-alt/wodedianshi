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

    @Test public void replayFinishIsIdempotentAndRequiresMatchingCurrentTarget() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey liveKey = new PlaybackHealthGate.SessionKey(
                live.generation, live.mediaId);
        ReplayPlaybackRequest request = request(liveKey);
        assertFalse(ReplayPlaybackHandoffPolicy.mayBeginFinish(request, live, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayBeginFinish(request, null, false));

        PlaybackSessionAuthority.Session replay = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        assertTrue(ReplayPlaybackHandoffPolicy.mayBeginFinish(request, replay, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayBeginFinish(request, replay, true));
        PlaybackSessionAuthority.Session wrongReplay = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, "replay:another-programme");
        assertFalse(ReplayPlaybackHandoffPolicy.mayBeginFinish(request, wrongReplay, false));
    }

    @Test public void vodTakeoverRemainsOwnerWhenReplayReleaseContinuationCompletesLate() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey liveKey = new PlaybackHealthGate.SessionKey(
                live.generation, live.mediaId);
        ReplayPlaybackRequest request = request(liveKey);
        PlaybackSessionAuthority.Session replay = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey replayHealth = new PlaybackHealthGate.SessionKey(
                replay.generation, replay.mediaId);

        // The accepted VOD click claims authority before the older replay
        // release-result callback and queued VOD continuation are drained.
        PlaybackSessionAuthority.Session vod = authority.begin(
                PlaybackSessionAuthority.Target.VOD, "vod:item-2");
        assertTrue(authority.isCurrent(vod));
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                9L, 9L, request, null, replay, vod, authority,
                replayHealth, null));
        assertTrue(authority.isCurrent(vod));
        assertEquals(PlaybackSessionAuthority.Target.VOD, authority.current().target);
    }

    @Test public void cancelledPreStartHandoffCanResumeLatestLiveOnlyAfterFullRelease() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey health = new PlaybackHealthGate.SessionKey(
                live.generation, live.mediaId);
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket media3 = barrier.registerEngine();
        PlaybackReleaseBarrier.Ticket libVlc = barrier.registerEngine();
        barrier.seal();

        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, true, true,
                false, false, false));
        media3.confirmReleased();
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, true, true,
                false, false, false));
        libVlc.confirmReleased();
        assertTrue(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, true, true,
                false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, false, true,
                false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, true, false,
                false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, true, true,
                true, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, true, true,
                false, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, barrier, true, true,
                false, false, true));
        PlaybackReleaseBarrier failedBarrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket failedMedia3 = failedBarrier.registerEngine();
        PlaybackReleaseBarrier.Ticket failedVlc = failedBarrier.registerEngine();
        failedBarrier.seal();
        failedMedia3.confirmReleased();
        failedVlc.fail();
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, health, failedBarrier, true, true,
                false, false, false));
        PlaybackHealthGate.SessionKey staleHealth = new PlaybackHealthGate.SessionKey(
                health.generation + 1L, health.mediaId);
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, live, health, staleHealth, barrier, true, true,
                false, false, false));
        PlaybackSessionAuthority.Session newer = authority.begin(
                PlaybackSessionAuthority.Target.VOD, "vod:item-1");
        assertFalse(ReplayPlaybackHandoffPolicy.mayResumeLiveAfterCancelledHandoff(
                authority, live, newer, health, health, barrier, true, true,
                false, false, false));
    }

    @Test public void pendingLiveTuneRequiresExactLatestIntentAndSafeLifecycle() {
        assertTrue(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 4, "source:4", "source:4", true, false, false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 13L, 4, 4, "source:4", "source:4", true, false, false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 5, "source:4", "source:4", true, false, false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 4, "source:4", "source:changed", true, false, false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 4, "source:4", "source:4", false, false, false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 4, "source:4", "source:4", true, true, false, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 4, "source:4", "source:4", true, false, true, false, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 4, "source:4", "source:4", true, false, false, true, false));
        assertFalse(ReplayPlaybackHandoffPolicy.mayRunPendingLiveTune(
                12L, 12L, 4, 4, "source:4", "source:4", true, false, false, false, true));
    }

    @Test public void backgroundedReplayResumesOriginLiveIntentNotReplayTarget() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        assertFalse(ReplayPlaybackHandoffPolicy.shouldResumeLiveAfterBackground(false, live));

        PlaybackSessionAuthority.Session replay = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, "replay:programme-1");
        assertTrue(ReplayPlaybackHandoffPolicy.shouldResumeLiveAfterBackground(false, replay));
        assertTrue(ReplayPlaybackHandoffPolicy.shouldResumeLiveAfterBackground(true, live));
        assertTrue(ReplayPlaybackHandoffPolicy.shouldResumeLiveAfterBackground(true, null));

        PlaybackSessionAuthority.Session vod = authority.begin(
                PlaybackSessionAuthority.Target.VOD, "vod:item-1");
        assertFalse(ReplayPlaybackHandoffPolicy.shouldResumeLiveAfterBackground(false, vod));
        assertFalse(ReplayPlaybackHandoffPolicy.shouldResumeLiveAfterBackground(false, null));
    }

    @Test public void releaseContinuationRequiresEveryCapturedIdentityToRemainCurrent() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey liveKey = new PlaybackHealthGate.SessionKey(
                live.generation, live.mediaId);
        ReplayPlaybackRequest request = request(liveKey);
        PlaybackSessionAuthority.Session replayTarget = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey health = new PlaybackHealthGate.SessionKey(
                replayTarget.generation, replayTarget.mediaId);

        assertTrue(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, request, replayTarget, replayTarget,
                authority, health, health));
    }

    @Test public void releaseContinuationRejectsEachStaleOwnerDimension() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey liveKey = new PlaybackHealthGate.SessionKey(
                live.generation, live.mediaId);
        ReplayPlaybackRequest request = request(liveKey);
        PlaybackSessionAuthority.Session replayTarget = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey health = new PlaybackHealthGate.SessionKey(
                replayTarget.generation, replayTarget.mediaId);
        ReplayPlaybackRequest otherRequest = request(liveKey);
        PlaybackSessionAuthority otherAuthority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session otherTarget = otherAuthority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey otherHealth = new PlaybackHealthGate.SessionKey(
                health.generation + 1L, health.mediaId);

        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 8L, request, request, replayTarget, replayTarget,
                authority, health, health));
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, otherRequest, replayTarget, replayTarget,
                authority, health, health));
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, request, replayTarget, otherTarget,
                authority, health, health));
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, request, replayTarget, replayTarget,
                authority, health, otherHealth));
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, request, replayTarget, replayTarget,
                authority, null, health));
        PlaybackHealthGate.SessionKey mismatchedExpectedHealth =
                new PlaybackHealthGate.SessionKey(health.generation + 1L, health.mediaId);
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, request, replayTarget, replayTarget,
                authority, mismatchedExpectedHealth, mismatchedExpectedHealth));
        PlaybackHealthGate.SessionKey wrongReplayMedia =
                new PlaybackHealthGate.SessionKey(health.generation, "replay:other");
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, request, replayTarget, replayTarget,
                authority, wrongReplayMedia, wrongReplayMedia));

        authority.begin(PlaybackSessionAuthority.Target.VOD, "vod:item-2");
        assertFalse(ReplayPlaybackHandoffPolicy.isCurrentReleaseContinuation(
                7L, 7L, request, request, replayTarget, replayTarget,
                authority, health, health));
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

    @Test public void startRejectsRequestWithoutRestorableOriginRoute() {
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(19, "live:channel-1");
        ReplayPlaybackRequest request = request(live, false);
        assertNotNull(request);
        assertFalse(request.hasRestorableOrigin());
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, live, true, true, true, false));
    }

    @Test public void startRequiresCurrentTopLevelLiveAuthority() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session target = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                target.generation, target.mediaId);
        ReplayPlaybackRequest request = request(live);
        assertTrue(ReplayPlaybackHandoffPolicy.mayStart(request, authority, target,
                live, true, true, true, false));
        authority.begin(PlaybackSessionAuthority.Target.VOD, "vod:item-1");
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, authority, target,
                live, true, true, true, false));
        PlaybackSessionAuthority.Session wrongTarget = authority.begin(
                PlaybackSessionAuthority.Target.VOD, live.mediaId);
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, authority, wrongTarget,
                live, true, true, true, false));
    }

    @Test public void startRejectsSameMediaIdWithDifferentEngineGeneration() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session target = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey captured = new PlaybackHealthGate.SessionKey(
                target.generation, target.mediaId);
        ReplayPlaybackRequest request = request(captured);
        PlaybackHealthGate.SessionKey mismatched = new PlaybackHealthGate.SessionKey(
                target.generation + 1L, target.mediaId);
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, authority, target,
                mismatched, true, true, true, false));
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

    @Test public void beginReplayTargetPublishesOnlyAfterConfirmedSafeHandoff() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session target = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                target.generation, target.mediaId);
        ReplayPlaybackRequest request = request(live);
        assertNull(ReplayPlaybackHandoffPolicy.beginReplayTarget(request, authority, target,
                live, false, true, true, false));
        assertTrue(authority.isCurrent(target));
        PlaybackSessionAuthority.Session replay = ReplayPlaybackHandoffPolicy.beginReplayTarget(
                request, authority, target, live, true, true, true, false);
        assertNotNull(replay);
        assertEquals(PlaybackSessionAuthority.Target.REPLAY, replay.target);
        assertTrue(authority.isCurrent(replay));
        authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-2");
        assertNull(ReplayPlaybackHandoffPolicy.beginReplayTarget(request, authority, target,
                live, true, true, true, false));
    }

    @Test public void restoreRequiresCurrentTopLevelReplayAuthority() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session liveTarget = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                liveTarget.generation, liveTarget.mediaId);
        ReplayPlaybackRequest request = request(live);
        PlaybackSessionAuthority.Session replayTarget = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey replay = new PlaybackHealthGate.SessionKey(
                replayTarget.generation, replayTarget.mediaId);
        assertTrue(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, replayTarget,
                replay, replay, true, "live-channel-key:7", "playlist-source:exact-7", true, false));
        authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-2");
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, replayTarget,
                replay, replay, true, "live-channel-key:7", "playlist-source:exact-7", true, false));
        PlaybackSessionAuthority.Session wrongTarget = authority.begin(
                PlaybackSessionAuthority.Target.VOD, request.mediaId);
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, wrongTarget,
                replay, replay, true, "live-channel-key:7", "playlist-source:exact-7", true, false));
    }

    @Test public void restoreRejectsSameMediaIdWithDifferentAuthorityGeneration() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session liveTarget = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                liveTarget.generation, liveTarget.mediaId);
        ReplayPlaybackRequest request = request(live);
        PlaybackSessionAuthority.Session replayTarget = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey mismatched = new PlaybackHealthGate.SessionKey(
                replayTarget.generation + 1L, replayTarget.mediaId);
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, replayTarget,
                mismatched, mismatched, true, "live-channel-key:7",
                "playlist-source:exact-7", true, false));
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

    @Test public void barrierAwareStartRequiresEveryEngineToConfirmRelease() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session liveTarget = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                liveTarget.generation, liveTarget.mediaId);
        ReplayPlaybackRequest request = request(live);
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket media3 = barrier.registerEngine();
        PlaybackReleaseBarrier.Ticket libVlc = barrier.registerEngine();
        barrier.seal();

        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, authority, liveTarget,
                live, barrier, true, true, false));
        media3.confirmReleased();
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, authority, liveTarget,
                live, barrier, true, true, false));
        libVlc.confirmReleased();
        assertTrue(ReplayPlaybackHandoffPolicy.mayStart(request, authority, liveTarget,
                live, barrier, true, true, false));
        assertNotNull(ReplayPlaybackHandoffPolicy.beginReplayTarget(request, authority,
                liveTarget, live, barrier, true, true, false));
    }

    @Test public void barrierAwareStartRejectsAnyEngineReleaseFailure() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session liveTarget = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                liveTarget.generation, liveTarget.mediaId);
        ReplayPlaybackRequest request = request(live);
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket media3 = barrier.registerEngine();
        PlaybackReleaseBarrier.Ticket libVlc = barrier.registerEngine();
        barrier.seal();

        media3.fail();
        libVlc.confirmReleased();
        assertEquals(PlaybackReleaseBarrier.State.FAILED, barrier.state());
        assertFalse(ReplayPlaybackHandoffPolicy.mayStart(request, authority, liveTarget,
                live, barrier, true, true, false));
        assertNull(ReplayPlaybackHandoffPolicy.beginReplayTarget(request, authority,
                liveTarget, live, barrier, true, true, false));
        assertTrue(authority.isCurrent(liveTarget));
    }


    @Test public void restoreRequiresCompletedReplayReleaseBarrier() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session liveTarget = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                liveTarget.generation, liveTarget.mediaId);
        ReplayPlaybackRequest request = request(live);
        PlaybackSessionAuthority.Session replayTarget = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey replay = new PlaybackHealthGate.SessionKey(
                replayTarget.generation, replayTarget.mediaId);
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket media3 = barrier.registerEngine();
        PlaybackReleaseBarrier.Ticket libVlc = barrier.registerEngine();
        barrier.seal();

        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, replayTarget,
                replay, replay, barrier, "live-channel-key:7", "playlist-source:exact-7", true, false));
        media3.confirmReleased();
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, replayTarget,
                replay, replay, barrier, "live-channel-key:7", "playlist-source:exact-7", true, false));
        libVlc.confirmReleased();
        assertTrue(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, replayTarget,
                replay, replay, barrier, "live-channel-key:7", "playlist-source:exact-7", true, false));
    }

    @Test public void restoreRejectsFailedReplayReleaseBarrier() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session liveTarget = authority.begin(
                PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackHealthGate.SessionKey live = new PlaybackHealthGate.SessionKey(
                liveTarget.generation, liveTarget.mediaId);
        ReplayPlaybackRequest request = request(live);
        PlaybackSessionAuthority.Session replayTarget = authority.begin(
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
        PlaybackHealthGate.SessionKey replay = new PlaybackHealthGate.SessionKey(
                replayTarget.generation, replayTarget.mediaId);
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket media3 = barrier.registerEngine();
        PlaybackReleaseBarrier.Ticket libVlc = barrier.registerEngine();
        barrier.seal();

        media3.fail();
        libVlc.confirmReleased();
        assertEquals(PlaybackReleaseBarrier.State.FAILED, barrier.state());
        assertFalse(ReplayPlaybackHandoffPolicy.mayRestore(request, authority, replayTarget,
                replay, replay, barrier, "live-channel-key:7", "playlist-source:exact-7", true, false));
    }


    @Test public void replayAudioHealthRequiresKnownIncreasingBufferCounter() {
        assertTrue(ReplayPlaybackHandoffPolicy.hasAudioBufferAdvanced(10L, 11L));
        assertFalse(ReplayPlaybackHandoffPolicy.hasAudioBufferAdvanced(10L, 10L));
        assertFalse(ReplayPlaybackHandoffPolicy.hasAudioBufferAdvanced(10L, 9L));
        assertFalse(ReplayPlaybackHandoffPolicy.hasAudioBufferAdvanced(10L, -1L));
        assertFalse(ReplayPlaybackHandoffPolicy.hasAudioBufferAdvanced(-1L, 1L));
    }

    @Test public void replayAudioTrackInspectionRetriesProvisionalZeroAndUnknown() {
        assertTrue(ReplayPlaybackHandoffPolicy.shouldRetryReplayAudioTrackInspection(0, 1));
        assertTrue(ReplayPlaybackHandoffPolicy.shouldRetryReplayAudioTrackInspection(0, 2));
        assertFalse(ReplayPlaybackHandoffPolicy.shouldRetryReplayAudioTrackInspection(0, 3));
        assertTrue(ReplayPlaybackHandoffPolicy.shouldRetryReplayAudioTrackInspection(-1, 1));
        assertTrue(ReplayPlaybackHandoffPolicy.shouldRetryReplayAudioTrackInspection(-1, 2));
        assertFalse(ReplayPlaybackHandoffPolicy.shouldRetryReplayAudioTrackInspection(-1, 3));
        assertFalse(ReplayPlaybackHandoffPolicy.shouldRetryReplayAudioTrackInspection(1, 1));
    }
}
