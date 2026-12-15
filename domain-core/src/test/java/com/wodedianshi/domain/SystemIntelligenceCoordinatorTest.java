package com.wodedianshi.domain;

import com.wodedianshi.domain.core.recovery.ModuleRecoveryPolicy;
import com.wodedianshi.domain.recovery.PlaybackRecoveryPolicy;
import com.wodedianshi.domain.recovery.ReplayPlaybackHandoffPolicy;
import org.junit.Test;
import static org.junit.Assert.*;

public class SystemIntelligenceCoordinatorTest {

    @Test public void moduleRecoveryUsesTheSameGlobalIntelligenceEntryPoint() {
        ModuleRecoveryPolicy.Decision d = SystemIntelligenceCoordinator.decideModuleRecovery(
                new ModuleRecoveryPolicy.Input(ModuleRecoveryPolicy.FailureKind.TRANSIENT_IO,
                        0, 100_000L, 0L, false, true, false, false));
        assertEquals(ModuleRecoveryPolicy.Action.RETRY_WITH_BACKOFF, d.action);
        assertEquals(5_000L, d.delayMs);
    }

    @Test public void replayHandoffUsesTheGlobalIntelligenceEntryPoint() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        ReplayPlaybackHandoffPolicy.Decision d = c.onReplayHandoff(
                new ReplayPlaybackHandoffPolicy.Input(
                        ReplayPlaybackHandoffPolicy.Phase.IDLE,
                        ReplayPlaybackHandoffPolicy.Event.BEGIN_REPLAY,
                        4, 4, false, true));
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.WAITING_FOR_LIVE_PAUSE, d.nextPhase);
        assertEquals(ReplayPlaybackHandoffPolicy.Action.PAUSE_LIVE, d.action);
    }

    @Test public void replayHandoffRejectsStaleCallbacksThroughGlobalEntryPoint() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        ReplayPlaybackHandoffPolicy.Decision d = c.onReplayHandoff(
                new ReplayPlaybackHandoffPolicy.Input(
                        ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING,
                        ReplayPlaybackHandoffPolicy.Event.END_REPLAY,
                        9, 8, true, true));
        assertEquals(ReplayPlaybackHandoffPolicy.Action.REJECT_STALE_EVENT, d.action);
        assertEquals(ReplayPlaybackHandoffPolicy.Phase.REPLAY_PLAYING, d.nextPhase);
    }

    private SystemIntelligenceCoordinator.PlaybackFailureEvent event(String id, long generation, String media) {
        return new SystemIntelligenceCoordinator.PlaybackFailureEvent(id, generation, media,
                PlaybackRecoveryPolicy.Failure.NETWORK);
    }
    private SystemIntelligenceCoordinator.PlaybackSnapshot snapshot(long generation, String media,
            boolean network, boolean active) {
        return new SystemIntelligenceCoordinator.PlaybackSnapshot(generation, media, active,
                network, true, false, true, false, 0, 0, false);
    }

    @Test public void offlineFailureIsRetainedAndReevaluatedWhenNetworkReturns() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.SystemDecision waiting =
                c.onPlaybackFailure(event("e1", 7, "m7"), snapshot(7, "m7", false, true));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, waiting.action);
        assertTrue(c.hasPendingPlaybackEvent());
        SystemIntelligenceCoordinator.SystemDecision resumed =
                c.onEnvironmentChanged(snapshot(7, "m7", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, resumed.action);
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void oldFailureCannotResumeAgainstNewChannel() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        c.onPlaybackFailure(event("e1", 7, "m7"), snapshot(7, "m7", false, true));
        SystemIntelligenceCoordinator.SystemDecision stale =
                c.onEnvironmentChanged(snapshot(8, "m8", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT, stale.action);
        assertFalse(c.hasPendingPlaybackEvent());
    }

    @Test public void staleInFlightRecoveryReleasesExecutionOwnershipForNewSession() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.SystemDecision old =
                c.onPlaybackFailure(event("old-in-flight", 7, "m7"), snapshot(7, "m7", true, true));
        assertTrue(c.isExecutionInFlight());

        SystemIntelligenceCoordinator.SystemDecision expired =
                c.onEnvironmentChanged(snapshot(8, "m8", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT, expired.action);
        assertFalse(c.hasPendingPlaybackEvent());
        assertFalse(c.isExecutionInFlight());
        assertFalse(c.onExecutionResult(old,
                SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 7, "m7"));

        SystemIntelligenceCoordinator.SystemDecision current =
                c.onPlaybackFailure(event("new-session", 8, "m8"), snapshot(8, "m8", true, true));
        assertEquals("new-session", current.eventId);
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, current.action);
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void newSessionFailureSupersedesWaitingOldSessionEvent() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.SystemDecision oldWaiting =
                c.onPlaybackFailure(event("old", 7, "m7"), snapshot(7, "m7", false, true));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, oldWaiting.action);

        SystemIntelligenceCoordinator.SystemDecision current =
                c.onPlaybackFailure(event("new", 8, "m8"), snapshot(8, "m8", true, true));
        assertEquals("new", current.eventId);
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, current.action);
        assertFalse(c.onExecutionResult(oldWaiting,
                SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 7, "m7"));
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void newSessionFailureSupersedesInFlightOldSessionExecution() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.SystemDecision old =
                c.onPlaybackFailure(event("old-running", 7, "m7"), snapshot(7, "m7", true, true));
        assertTrue(c.isExecutionInFlight());

        SystemIntelligenceCoordinator.SystemDecision current =
                c.onPlaybackFailure(event("new-running", 8, "m8"), snapshot(8, "m8", true, true));
        assertEquals("new-running", current.eventId);
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, current.action);
        assertTrue(c.isExecutionInFlight());
        assertFalse(c.onExecutionResult(old,
                SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 7, "m7"));
        assertTrue(c.hasPendingPlaybackEvent());
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void ownershipCheckProtectsAnotherPlaybackModuleEvent() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent vod = event("vod-current", 12, "vod-12");
        SystemIntelligenceCoordinator.SystemDecision waiting =
                c.onPlaybackFailure(vod, snapshot(12, "vod-12", false, true));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, waiting.action);

        assertTrue(c.ownsPendingPlaybackEvent("vod-current", 12, "vod-12"));
        assertFalse(c.ownsPendingPlaybackEvent("live-old", 7, "live-7"));
        assertFalse(c.ownsPendingPlaybackEvent("vod-current", 11, "vod-12"));
        assertFalse(c.ownsPendingPlaybackEvent("vod-current", 12, "other-media"));
    }

    @Test public void staleIncomingEventCannotClearCurrentPendingRecovery() {
        // Evaluate an old event against the current owner's identity, not an old snapshot.
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        c.onPlaybackFailure(event("current", 8, "m8"), snapshot(8, "m8", false, true));

        SystemIntelligenceCoordinator.SystemDecision stale =
                c.onPlaybackFailure(event("stale", 7, "m7"), snapshot(8, "m8", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT, stale.action);
        assertTrue(c.hasPendingPlaybackEvent());

        SystemIntelligenceCoordinator.SystemDecision resumed =
                c.onEnvironmentChanged(snapshot(8, "m8", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, resumed.action);
    }

    @Test public void duplicateEventDoesNotCreateSecondExecution() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent e = event("e1", 7, "m7");
        SystemIntelligenceCoordinator.SystemDecision first =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        SystemIntelligenceCoordinator.SystemDecision duplicate =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertSame(first, duplicate);
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void differentFaultCannotRaceAnOwnedRecovery() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        c.onPlaybackFailure(event("e1", 7, "m7"), snapshot(7, "m7", true, true));
        SystemIntelligenceCoordinator.SystemDecision second =
                c.onPlaybackFailure(event("e2", 7, "m7"), snapshot(7, "m7", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, second.action);
    }

    @Test public void executionResultMustMatchEventGenerationAndMediaIdentity() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.SystemDecision d =
                c.onPlaybackFailure(event("e1", 7, "m7"), snapshot(7, "m7", true, true));
        assertFalse(c.onExecutionResult(d, SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 8, "m8"));
        assertTrue(c.isExecutionInFlight());
        assertTrue(c.onExecutionResult(d, SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 7, "m7"));
        assertFalse(c.hasPendingPlaybackEvent());
    }

    @Test public void completedEventCannotStartASecondRecoveryWhenLateDuplicateArrives() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent e = event("e1", 7, "m7");
        SystemIntelligenceCoordinator.SystemDecision first =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertTrue(c.onExecutionResult(first, SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 7, "m7"));
        SystemIntelligenceCoordinator.SystemDecision duplicate =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, duplicate.action);
        assertFalse(c.isExecutionInFlight());
        assertFalse(c.hasPendingPlaybackEvent());
    }

    @Test public void inactiveOwnerSnapshotClearsPendingRecoveryWithoutExecutingIt() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent e = event("inactive-owner", 7, "m7");
        SystemIntelligenceCoordinator.SystemDecision waiting =
                c.onPlaybackFailure(e, snapshot(7, "m7", false, true));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, waiting.action);
        assertTrue(c.hasPendingPlaybackEvent());
        SystemIntelligenceCoordinator.SystemDecision inactive =
                c.onEnvironmentChanged(snapshot(7, "m7", true, false));
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, inactive.action);
        assertFalse(c.isExecutionInFlight());
        assertFalse(c.hasPendingPlaybackEvent());
        assertFalse(c.onExecutionResult(waiting,
                SystemIntelligenceCoordinator.ExecutionStatus.CANCELLED, 7, "m7"));
    }

    @Test public void cancelledExecutionReleasesCoordinatorOwnershipAndCompletesEvent() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent e = event("cancelled", 7, "m7");
        SystemIntelligenceCoordinator.SystemDecision d =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertTrue(c.isExecutionInFlight());

        assertTrue(c.onExecutionResult(d,
                SystemIntelligenceCoordinator.ExecutionStatus.CANCELLED, 7, "m7"));
        assertFalse(c.isExecutionInFlight());
        assertFalse(c.hasPendingPlaybackEvent());

        SystemIntelligenceCoordinator.SystemDecision late =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, late.action);
    }

    @Test public void failedExecutionCanBeReevaluatedFromFreshOwnerSnapshot() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.SystemDecision d =
                c.onPlaybackFailure(event("e1", 7, "m7"), snapshot(7, "m7", true, true));
        assertTrue(c.onExecutionResult(d, SystemIntelligenceCoordinator.ExecutionStatus.FAILED, 7, "m7"));
        assertFalse(c.isExecutionInFlight());
        SystemIntelligenceCoordinator.SystemDecision next =
                c.onEnvironmentChanged(snapshot(7, "m7", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, next.action);
    }

    @Test public void duplicateAfterFailedExecutionWaitsForFreshSnapshotReevaluation() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent e = event("e1", 7, "m7");
        SystemIntelligenceCoordinator.SystemDecision first =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertTrue(c.onExecutionResult(first,
                SystemIntelligenceCoordinator.ExecutionStatus.FAILED, 7, "m7"));

        SystemIntelligenceCoordinator.SystemDecision duplicate =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, duplicate.action);
        assertFalse(c.isExecutionInFlight());

        SystemIntelligenceCoordinator.SystemDecision reevaluated =
                c.onEnvironmentChanged(snapshot(7, "m7", true, true));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, reevaluated.action);
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void staleDecisionTokenCannotCompleteReevaluatedExecution() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent e = event("token-refresh", 7, "m7");
        SystemIntelligenceCoordinator.SystemDecision first =
                c.onPlaybackFailure(e, snapshot(7, "m7", true, true));
        assertTrue(c.onExecutionResult(first,
                SystemIntelligenceCoordinator.ExecutionStatus.FAILED, 7, "m7"));

        SystemIntelligenceCoordinator.SystemDecision refreshed =
                c.onEnvironmentChanged(snapshot(7, "m7", true, true));
        assertNotSame(first, refreshed);
        assertTrue(c.isExecutionInFlight());
        assertFalse(c.onExecutionResult(first,
                SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 7, "m7"));
        assertTrue(c.isExecutionInFlight());
        assertTrue(c.onExecutionResult(refreshed,
                SystemIntelligenceCoordinator.ExecutionStatus.SUCCEEDED, 7, "m7"));
        assertFalse(c.isExecutionInFlight());
        assertFalse(c.hasPendingPlaybackEvent());
    }

    @Test public void unconfirmedDecoderReleaseRemainsWaitingUntilFreshSnapshotConfirmsIt() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackFailureEvent engineFailure =
                new SystemIntelligenceCoordinator.PlaybackFailureEvent("e1", 7, "m7",
                        PlaybackRecoveryPolicy.Failure.ENGINE);
        SystemIntelligenceCoordinator.PlaybackSnapshot unsafe =
                new SystemIntelligenceCoordinator.PlaybackSnapshot(7, "m7", true, true,
                        false, true, true, false, 0, 0, false);
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_DECODER_RELEASE,
                c.onPlaybackFailure(engineFailure, unsafe).action);
        SystemIntelligenceCoordinator.PlaybackSnapshot safe =
                new SystemIntelligenceCoordinator.PlaybackSnapshot(7, "m7", true, true,
                        true, true, true, false, 0, 0, false);
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_ENGINE,
                c.onEnvironmentChanged(safe).action);
    }

    @Test public void coordinatorOwnsChannelFallbackWhenNoBackupSourceExists() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackSnapshot state =
                new SystemIntelligenceCoordinator.PlaybackSnapshot(7, "m7", true,
                        true, true, false, false, true, 0, 0, false);
        SystemIntelligenceCoordinator.SystemDecision d =
                c.onPlaybackFailure(event("channel-fallback", 7, "m7"), state);
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_CHANNEL, d.action);
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void coordinatorStopsWhenAllRecoveryCandidatesAreExhausted() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackSnapshot state =
                new SystemIntelligenceCoordinator.PlaybackSnapshot(7, "m7", true,
                        true, true, false, false, false, 0, 0, false);
        SystemIntelligenceCoordinator.SystemDecision d =
                c.onPlaybackFailure(event("stop-exhausted", 7, "m7"), state);
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, d.action);
        assertTrue(c.isExecutionInFlight());
    }

    @Test public void inactivePlaybackDoesNotStartRecoveryExecution() {
        SystemIntelligenceCoordinator c = new SystemIntelligenceCoordinator();
        SystemIntelligenceCoordinator.PlaybackSnapshot state =
                new SystemIntelligenceCoordinator.PlaybackSnapshot(7, "m7", false,
                        true, true, true, true, true, 0, 0, false);
        SystemIntelligenceCoordinator.SystemDecision d =
                c.onPlaybackFailure(event("inactive", 7, "m7"), state);
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, d.action);
        assertFalse(c.isExecutionInFlight());
        assertFalse(c.hasPendingPlaybackEvent());
    }
}
