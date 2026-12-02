package com.wodedianshi.tv.resilience;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

    @Test public void concurrentWatchdogSignalsStillClaimOnlyOneRecovery() throws Exception {
        final int contenders = 16;
        final LiveRecoveryGate gate = new LiveRecoveryGate();
        gate.beginSession("9:4:2");
        final CountDownLatch ready = new CountDownLatch(contenders);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(contenders);
        final AtomicInteger winners = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        try {
            for (int i = 0; i < contenders; i++) {
                pool.execute(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        if (gate.tryBeginRecovery("9:4:2")) winners.incrementAndGet();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } finally {
                        finished.countDown();
                    }
                });
            }
            assertTrue("all watchdog contenders should be ready",
                    ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertTrue("all watchdog contenders should finish",
                    finished.await(5, TimeUnit.SECONDS));
            assertEquals(1, winners.get());
            assertTrue(gate.isRecoveryStartedFor("9:4:2"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test public void invalidatedSessionCannotClaimAfterNewSessionStarts() {
        LiveRecoveryGate gate = new LiveRecoveryGate();
        gate.beginSession("10:1:0");
        gate.invalidate();
        gate.beginSession("11:1:0");

        assertFalse(gate.tryBeginRecovery("10:1:0"));
        assertTrue(gate.tryBeginRecovery("11:1:0"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void blankSessionIsRejected() {
        new LiveRecoveryGate().beginSession(" ");
    }
}
