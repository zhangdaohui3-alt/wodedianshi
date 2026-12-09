package com.wodedianshi.domain.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayPlaybackHandoffPolicyTest {
    private final ReplayPlaybackHandoffPolicy policy = new ReplayPlaybackHandoffPolicy();

    private ReplayPlaybackHandoffPolicy.Decision decide(
            ReplayPlaybackHandoffPolicy.Phase phase,
            ReplayPlaybackHandoffPolicy.Event event,
            long activeGeneration,
            long eventGeneration,
            boolean released,
            boolean candidate) {
        return policy.decide(new ReplayPlaybackHandoffPolicy.Input(
                phase, event, activeGeneration, eventGeneration, released, candidate));
    }

    @Test public void beginsByPausingLiveBeforeRelease() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.IDLE,
                ReplayPlaybackHandoffPolicy.Event.BEGIN_REPLAY, 7, 7, false, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_PAUSE, d.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.PAUSE_LIVE, d.action);
    }

    @Test public void noCandidateFailsWithoutTouchingLivePlayer() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.IDLE,
                ReplayPlaybackHandoffPolicy.Event.BEGIN_REPLAY, 7, 7, false, false);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.FAILED, d.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.NONE, d.action);
    }

    @Test public void releaseMustPrecedeReplayResolution() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_PAUSE,
                ReplayPlaybackHandoffPolicy.Event.LIVE_PAUSED, 2, 2, false, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RELEASE_ACTIVE_PLAYER, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_RELEASE, d.nextPhase);
    }

    @Test public void confirmedLiveReleaseAllowsResolver() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_RELEASE,
                ReplayPlaybackHandoffPolicy.Event.DECODER_RELEASED, 2, 2, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RESOLVE_REPLAY, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY, d.nextPhase);
    }

    @Test public void unconfirmedReleaseNeverStartsReplay() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_RELEASE,
                ReplayPlaybackHandoffPolicy.Event.DECODER_RELEASED, 2, 2, false, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.QUARANTINE_DECODER, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.FAILED, d.nextPhase);
    }

    @Test public void resolvedCandidateStartsReplay() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_RESOLVED, 3, 3, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.START_REPLAY, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING, d.nextPhase);
    }

    @Test public void resolvedCandidateCannotStartWithoutReleaseConfirmation() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_RESOLVED, 3, 3, false, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.FAILED, d.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.QUARANTINE_DECODER, d.action);
    }

    @Test public void emptyResolverResultReturnsThroughReleaseBarrier() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_RESOLVED, 3, 3, true, false);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RELEASE_ACTIVE_PLAYER, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE, d.nextPhase);
    }

    @Test public void renderedReplayFirstFrameConfirmsWithoutChangingPlaybackOwner() {
        ReplayPlaybackHandoffPolicy.Decision started = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_RESOLVED, 3, 3, true, true);
        ReplayPlaybackHandoffPolicy.Decision frame = decide(
                started.nextPhase,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_FIRST_FRAME, 3, 3, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING, frame.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.NONE, frame.action);
    }

    @Test public void replayEndReleasesBeforeLiveRestore() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                ReplayPlaybackHandoffPolicy.Event.END_REPLAY, 4, 4, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RELEASE_ACTIVE_PLAYER, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE, d.nextPhase);
    }

    @Test public void replayReleaseRestoresOriginalLive() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE,
                ReplayPlaybackHandoffPolicy.Event.DECODER_RELEASED, 4, 4, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RESTORE_ORIGINAL_LIVE, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.RESTORING_LIVE, d.nextPhase);
    }

    @Test public void liveRestorationCompletesHandoff() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESTORING_LIVE,
                ReplayPlaybackHandoffPolicy.Event.LIVE_RESTORED, 4, 4, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.COMPLETED, d.nextPhase);
    }

    @Test public void newerUserTuneCancelsAndNeverRestoresOldLive() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                ReplayPlaybackHandoffPolicy.Event.USER_TUNE, 8, 9, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.CANCEL_HANDOFF, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.CANCELLED, d.nextPhase);
    }

    @Test public void newerUserTuneCancelsEveryInFlightHandoffPhase() {
        ReplayPlaybackHandoffPolicy.Phase[] phases = {
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_PAUSE,
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_RELEASE,
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE,
                ReplayPlaybackHandoffPolicy.Phase.RESTORING_LIVE
        };
        for (ReplayPlaybackHandoffPolicy.Phase phase : phases) {
            ReplayPlaybackHandoffPolicy.Decision d = decide(
                    phase, ReplayPlaybackHandoffPolicy.Event.USER_TUNE,
                    20, 21, true, true);
            assertEquals("phase=" + phase,
                    ReplayPlaybackHandoffPolicy.Phase.CANCELLED, d.nextPhase);
            assertEquals("phase=" + phase,
                    ReplayPlaybackHandoffPolicy.Action.CANCEL_HANDOFF, d.action);
        }
    }

    @Test public void staleUserTuneCannotCancelAnyInFlightHandoffPhase() {
        ReplayPlaybackHandoffPolicy.Phase[] phases = {
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_PAUSE,
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_RELEASE,
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE,
                ReplayPlaybackHandoffPolicy.Phase.RESTORING_LIVE
        };
        for (ReplayPlaybackHandoffPolicy.Phase phase : phases) {
            ReplayPlaybackHandoffPolicy.Decision d = decide(
                    phase, ReplayPlaybackHandoffPolicy.Event.USER_TUNE,
                    21, 20, true, true);
            assertEquals("phase=" + phase, phase, d.nextPhase);
            assertEquals("phase=" + phase,
                    ReplayPlaybackHandoffPolicy.Action.REJECT_STALE_EVENT, d.action);
        }
    }

    @Test public void sameGenerationUserTuneCannotCancelReplayHandoff() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                ReplayPlaybackHandoffPolicy.Event.USER_TUNE, 8, 8, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.REJECT_STALE_EVENT, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING, d.nextPhase);
    }

    @Test public void staleReplayCallbackCannotChangeActivePhase() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                ReplayPlaybackHandoffPolicy.Event.END_REPLAY, 9, 8, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.REJECT_STALE_EVENT, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING, d.nextPhase);
    }

    @Test public void failedNativeReleaseQuarantinesDecoder() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE,
                ReplayPlaybackHandoffPolicy.Event.RELEASE_FAILED, 5, 5, false, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.QUARANTINE_DECODER, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.FAILED, d.nextPhase);
    }

    @Test public void endReplayIsRejectedBeforeReplayActuallyStarts() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Event.END_REPLAY, 6, 6, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.NONE, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY, d.nextPhase);
    }

    @Test public void replayResolutionFailureStillReturnsThroughReleaseBarrier() {
        ReplayPlaybackHandoffPolicy.Decision d = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_FAILED, 6, 6, true, false);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RELEASE_ACTIVE_PLAYER, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE, d.nextPhase);
    }

    @Test public void replayFailureWhileResolvingReleasesBeforeRestoringLive() {
        ReplayPlaybackHandoffPolicy.Decision failed = decide(
                ReplayPlaybackHandoffPolicy.Phase.RESOLVING_REPLAY,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_FAILED, 12, 12, true, false);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE,
                failed.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RELEASE_ACTIVE_PLAYER,
                failed.action);

        ReplayPlaybackHandoffPolicy.Decision released = decide(
                failed.nextPhase,
                ReplayPlaybackHandoffPolicy.Event.DECODER_RELEASED, 12, 12, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.RESTORING_LIVE,
                released.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RESTORE_ORIGINAL_LIVE,
                released.action);
    }

    @Test public void replayFailureAfterPlaybackAlsoUsesReleaseBarrier() {
        ReplayPlaybackHandoffPolicy.Decision failed = decide(
                ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                ReplayPlaybackHandoffPolicy.Event.REPLAY_FAILED, 13, 13, true, false);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE,
                failed.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.RELEASE_ACTIVE_PLAYER,
                failed.action);
    }

    @Test public void staleReleaseCallbackCannotRestoreLiveAfterUserTune() {
        ReplayPlaybackHandoffPolicy.Decision tuned = decide(
                ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_REPLAY_RELEASE,
                ReplayPlaybackHandoffPolicy.Event.USER_TUNE, 14, 15, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.CANCELLED, tuned.nextPhase);

        ReplayPlaybackHandoffPolicy.Decision staleRelease = decide(
                ReplayPlaybackHandoffPolicy.Phase.CANCELLED,
                ReplayPlaybackHandoffPolicy.Event.DECODER_RELEASED, 15, 14, true, true);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.CANCELLED,
                staleRelease.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.REJECT_STALE_EVENT,
                staleRelease.action);
    }
}
