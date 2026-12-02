package com.wodedianshi.tv.resilience;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveRecoveryGateTest {
    @Test public void onlyFirstWatchdogSignalCanClaimRecovery() {
        LiveRecoveryGate gate = new LiveRecoveryGate();
        gate.beginSession("1:0:0");

        assertTrue(gate.tryBeginRecovery("1:0:0"));
        assertFalse(gate.tryBeginRecovery("1:0:0"));
        assertTrue(gate.isRecoveryStartedFor("1:0:0"));
    }

    @Test public void newTuneOpensFreshGateAndRejectsOldCallbacks() {
        LiveRecoveryGate gate = new LiveRecoveryGate();
        gate.beginSession("1:0:0");
        assertTrue(gate.tryBeginRecovery("1:0:0"));

        gate.beginSession("2:1:0");
        assertFalse(gate.tryBeginRecovery("1:0:0"));
        assertFalse(gate.isRecoveryStartedFor("2:1:0"));
        assertTrue(gate.tryBeginRecovery("2:1:0"));
    }

    @Test public void invalidateRejectsLateWatchdogSignals() {
        LiveRecoveryGate gate = new LiveRecoveryGate();
        gate.beginSession("3:2:1");
        gate.invalidate();

        assertFalse(gate.isCurrent("3:2:1"));
        assertFalse(gate.tryBeginRecovery("3:2:1"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void blankSessionIsRejected() {
        new LiveRecoveryGate().beginSession(" ");
    }
}
