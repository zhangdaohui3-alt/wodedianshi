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

    @Test public void resetRestoresFreshState() {
        VodSourceHealthPolicy.Snapshot state =
                VodSourceHealthPolicy.recordFailure(VodSourceHealthPolicy.initial(), 5L);
        state = VodSourceHealthPolicy.reset();
        assertEquals(VodSourceHealthPolicy.State.HEALTHY, state.state);
        assertEquals(0, state.consecutiveFailures);
        assertEquals(0L, state.nextAttemptAtMs);
    }
}
