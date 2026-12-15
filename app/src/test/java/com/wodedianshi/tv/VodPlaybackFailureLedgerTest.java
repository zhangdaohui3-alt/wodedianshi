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

    @Test public void duplicateFailureCallbackDoesNotConsumeNextAttempt() {
        VodPlaybackFailureLedger ledger = new VodPlaybackFailureLedger();
        ledger.begin(30L);
        assertTrue(ledger.claimTerminalFailure(30L));
        assertFalse(ledger.claimTerminalFailure(30L));
        ledger.begin(31L);
        assertTrue(ledger.claimTerminalFailure(31L));
    }
}
