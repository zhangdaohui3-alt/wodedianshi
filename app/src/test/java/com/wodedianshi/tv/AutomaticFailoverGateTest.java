package com.wodedianshi.tv;

import static org.junit.Assert.*;
import org.junit.Test;

public class AutomaticFailoverGateTest {
    @Test public void rejectsMissingOrMalformedSessionIdentity() {
        AutomaticFailoverGate gate = new AutomaticFailoverGate();
        assertFalse(gate.claim(null));
        assertFalse(gate.claim(""));
        assertFalse(gate.claim("not-a-generation:2:0"));
        assertFalse(gate.claim(":2:0"));
    }

    @Test public void onlyFirstFailureCallbackCanClaimGeneration() {
        AutomaticFailoverGate gate = new AutomaticFailoverGate();
        assertTrue(gate.claim("41:2:0"));
        assertFalse(gate.claim("41:2:0"));
        assertFalse(gate.claim("41:2:1"));
    }

    @Test public void nextPlaybackGenerationCanFailoverIndependently() {
        AutomaticFailoverGate gate = new AutomaticFailoverGate();
        assertTrue(gate.claim("41:2:0"));
        assertTrue(gate.claim("42:2:1"));
        assertFalse(gate.claim("42:2:1"));
    }

    @Test public void delayedOlderGenerationCannotReclaimAfterNewerOne() {
        AutomaticFailoverGate gate = new AutomaticFailoverGate();
        assertTrue(gate.claim("41:2:0"));
        assertTrue(gate.claim("43:2:0"));
        assertFalse(gate.claim("42:2:0"));
        assertFalse(gate.claim("41:2:1"));
        assertFalse(gate.claim("43:2:1"));
    }

    @Test public void concurrentCallbacksCannotClaimSameGenerationTwice() throws Exception {
        final AutomaticFailoverGate gate = new AutomaticFailoverGate();
        final java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger accepted = new java.util.concurrent.atomic.AtomicInteger();
        Thread first = new Thread(() -> { await(start); if (gate.claim("99:0:0")) accepted.incrementAndGet(); });
        Thread second = new Thread(() -> { await(start); if (gate.claim("99:0:0")) accepted.incrementAndGet(); });
        first.start();
        second.start();
        start.countDown();
        first.join();
        second.join();
        assertEquals(1, accepted.get());
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try { latch.await(); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
