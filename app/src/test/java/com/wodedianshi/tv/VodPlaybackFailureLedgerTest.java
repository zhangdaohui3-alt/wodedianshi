package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodPlaybackFailureLedgerTest {
    @Test public void countsMedia3AndLibVlcAsOneRouteFailure() {
        VodPlaybackFailureLedger ledger = new VodPlaybackFailureLedger();
        ledger.begin(10L);
        assertTrue(ledger.claimTerminalFailure(10L));
        assertFalse(ledger.claimTerminalFailure(10L));
    }

    @Test public void nextRouteAttemptGetsItsOwnFailureSlot() {
        VodPlaybackFailureLedger ledger = new VodPlaybackFailureLedger();
        ledger.begin(10L);
        assertTrue(ledger.claimTerminalFailure(10L));
        ledger.begin(11L);
        assertTrue(ledger.claimTerminalFailure(11L));
    }

    @Test public void lateCallbackFromPreviousRouteCannotFailCurrentRoute() {
        VodPlaybackFailureLedger ledger = new VodPlaybackFailureLedger();
        ledger.begin(20L);
        ledger.begin(21L);
        assertFalse(ledger.claimTerminalFailure(20L));
        assertTrue(ledger.claimTerminalFailure(21L));
    }

    @Test public void circuitThresholdCountsFailedRoutesNotBothEngineErrors() {
        VodPlaybackFailureLedger ledger = new VodPlaybackFailureLedger();
        VodSourceHealthPolicy.Snapshot health = VodSourceHealthPolicy.initial();
        for (int route = 1; route <= VodSourceHealthPolicy.CIRCUIT_FAILURE_THRESHOLD; route++) {
            ledger.begin(route);
            assertTrue(ledger.claimTerminalFailure(route));
            // The second engine callback belongs to the same route and must not
            // contribute another health failure.
            assertFalse(ledger.claimTerminalFailure(route));
            health = VodSourceHealthPolicy.recordFailure(health, route * 60_000L);
        }
        assertEquals(VodSourceHealthPolicy.State.CIRCUIT_OPEN, health.state);
        assertEquals(VodSourceHealthPolicy.CIRCUIT_FAILURE_THRESHOLD,
                health.consecutiveFailures);
    }

    @Test public void duplicateFailureCallbackDoesNotConsumeNextAttempt() {
        VodPlaybackFailureLedger ledger = new VodPlaybackFailureLedger();
        ledger.begin(30L);
        assertTrue(ledger.claimTerminalFailure(30L));
        assertFalse(ledger.claimTerminalFailure(30L));
        ledger.begin(31L);
        assertTrue(ledger.claimTerminalFailure(31L));
    }
}
