package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSourceHealthPolicyTest {
    @Test public void firstTwoFailuresDegradeWithoutOpeningCircuit() {
        VodSourceHealthPolicy.Snapshot state = VodSourceHealthPolicy.initial();
        state = VodSourceHealthPolicy.recordFailure(state, 10_000L);
        assertEquals(VodSourceHealthPolicy.State.DEGRADED, state.state);
        assertFalse(state.canAttempt(69_999L));
        assertTrue(state.canAttempt(70_000L));
        state = VodSourceHealthPolicy.recordFailure(state, 80_000L);
        assertEquals(VodSourceHealthPolicy.State.DEGRADED, state.state);
        assertEquals(5 * 60_000L, state.nextAttemptAtMs - 80_000L);
    }

    @Test public void thirdFailureOpensCircuitAndRetryWindowIsEnforced() {
        VodSourceHealthPolicy.Snapshot state = VodSourceHealthPolicy.initial();
        state = VodSourceHealthPolicy.recordFailure(state, 1_000L);
        state = VodSourceHealthPolicy.recordFailure(state, 61_000L);
        state = VodSourceHealthPolicy.recordFailure(state, 361_000L);
        assertEquals(VodSourceHealthPolicy.State.CIRCUIT_OPEN, state.state);
        assertFalse(state.canAttempt(state.nextAttemptAtMs - 1L));
        assertTrue(state.canAttempt(state.nextAttemptAtMs));
    }

    @Test public void successClosesCircuitAndClearsFailureStreak() {
        VodSourceHealthPolicy.Snapshot state = VodSourceHealthPolicy.initial();
        for (int i = 0; i < 3; i++) {
            state = VodSourceHealthPolicy.recordFailure(state, i * 60_000L);
        }
        state = VodSourceHealthPolicy.recordSuccess(state, 1_000_000L);
        assertEquals(VodSourceHealthPolicy.State.HEALTHY, state.state);
        assertEquals(0, state.consecutiveFailures);
        assertEquals(1_000_000L, state.lastSuccessAtMs);
        assertTrue(state.canAttempt(1_000_000L));
    }

    @Test public void backoffIsCappedAndTimeAdditionDoesNotOverflow() {
        VodSourceHealthPolicy.Snapshot state = VodSourceHealthPolicy.initial();
        for (int i = 0; i < 8; i++) {
            state = VodSourceHealthPolicy.recordFailure(state, Long.MAX_VALUE - 100L);
        }
        assertEquals(Long.MAX_VALUE, state.nextAttemptAtMs);
        assertEquals(60 * 60_000L,
                VodSourceHealthPolicy.RETRY_BACKOFF_MS[
                        VodSourceHealthPolicy.RETRY_BACKOFF_MS.length - 1]);
    }

    @Test public void restoredSnapshotPreservesCircuitAndRetryDeadline() {
        VodSourceHealthPolicy.Snapshot restored = VodSourceHealthPolicy.restore(
                VodSourceHealthPolicy.State.CIRCUIT_OPEN, 3, 100L, 200L, 300L);
        assertEquals(VodSourceHealthPolicy.State.CIRCUIT_OPEN, restored.state);
        assertEquals(3, restored.consecutiveFailures);
        assertEquals(100L, restored.lastSuccessAtMs);
        assertEquals(200L, restored.lastFailureAtMs);
        assertEquals(300L, restored.nextAttemptAtMs);
        assertFalse(restored.canAttempt(299L));
        assertTrue(restored.canAttempt(300L));
    }

    @Test public void restoreNormalizesInconsistentAndNegativeValues() {
        VodSourceHealthPolicy.Snapshot restored = VodSourceHealthPolicy.restore(
                VodSourceHealthPolicy.State.HEALTHY, 2, -1L, -2L, -3L);
        assertEquals(VodSourceHealthPolicy.State.DEGRADED, restored.state);
        assertEquals(2, restored.consecutiveFailures);
        assertEquals(0L, restored.lastSuccessAtMs);
        assertEquals(0L, restored.lastFailureAtMs);
        assertEquals(0L, restored.nextAttemptAtMs);
    }

    @Test public void restoreCannotDowngradeThreeFailuresWhenStateLabelIsStale() {
        VodSourceHealthPolicy.Snapshot restored = VodSourceHealthPolicy.restore(
                VodSourceHealthPolicy.State.HEALTHY, 3, 100L, 200L, 300L);
        assertEquals(VodSourceHealthPolicy.State.CIRCUIT_OPEN, restored.state);
        assertEquals(3, restored.consecutiveFailures);
        assertFalse(restored.canAttempt(299L));
        assertTrue(restored.canAttempt(300L));
    }

    @Test public void restoreRebuildsMissingRetryDeadlineFromFailureTimestamp() {
        VodSourceHealthPolicy.Snapshot restored = VodSourceHealthPolicy.restore(
                VodSourceHealthPolicy.State.CIRCUIT_OPEN, 3, 100L, 200L, 0L);
        long expectedDeadline = 200L + 15 * 60_000L;
        assertEquals(expectedDeadline, restored.nextAttemptAtMs);
        assertFalse(restored.canAttempt(expectedDeadline - 1L));
        assertTrue(restored.canAttempt(expectedDeadline));
    }

    @Test public void restoreWithZeroFailuresClosesStaleCircuitLabel() {
        VodSourceHealthPolicy.Snapshot restored = VodSourceHealthPolicy.restore(
                VodSourceHealthPolicy.State.CIRCUIT_OPEN, 0, 100L, 200L, 300L);
        assertEquals(VodSourceHealthPolicy.State.HEALTHY, restored.state);
        assertEquals(0, restored.consecutiveFailures);
        assertEquals(0L, restored.nextAttemptAtMs);
        assertTrue(restored.canAttempt(0L));
    }

    @Test public void resetRestoresFreshState() {
        VodSourceHealthPolicy.Snapshot state =
                VodSourceHealthPolicy.recordFailure(VodSourceHealthPolicy.initial(), 5L);
        state = VodSourceHealthPolicy.reset();
        assertEquals(VodSourceHealthPolicy.State.HEALTHY, state.state);
        assertEquals(0, state.consecutiveFailures);
        assertEquals(0L, state.nextAttemptAtMs);
    }
}
