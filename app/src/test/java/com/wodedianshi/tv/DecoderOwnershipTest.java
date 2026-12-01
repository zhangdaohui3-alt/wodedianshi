package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class DecoderOwnershipTest {
    @Test public void secondScreenCannotAcquireUntilFirstReleases() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object first = new Object(), next = new Object();
        assertTrue(ownership.acquire(first));
        assertTrue(ownership.acquire(first));
        assertFalse(ownership.availableTo(next));
        assertFalse(ownership.acquire(next));
        ownership.release(next);
        assertFalse(ownership.acquire(next));
        ownership.release(first);
        assertTrue(ownership.acquire(next));
        ownership.release(first);
        assertFalse(ownership.acquire(first));
    }
    @Test public void uncertainReleaseRemainsQuarantined() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object first = new Object(), next = new Object();
        assertTrue(ownership.acquire(first));
        ownership.quarantine(first);
        ownership.release(first);
        assertFalse(ownership.acquire(next));
        assertFalse(ownership.acquire(first));
        assertFalse(ownership.availableTo(next));
    }
    @Test public void staleOwnerCannotQuarantineNewOwner() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object first = new Object(), next = new Object();
        assertTrue(ownership.acquire(first));
        ownership.release(first);
        assertTrue(ownership.acquire(next));
        ownership.quarantine(first);
        assertTrue(ownership.availableTo(next));
    }
    @Test public void concurrentAcquisitionHasExactlyOneWinner() throws Exception {
        final int callers = 24;
        DecoderOwnership ownership = new DecoderOwnership();
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(callers);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch finished = new java.util.concurrent.CountDownLatch(callers);
        java.util.concurrent.atomic.AtomicInteger winners = new java.util.concurrent.atomic.AtomicInteger();

        for (int i = 0; i < callers; i++) {
            final Object token = new Object();
            new Thread(() -> {
                ready.countDown();
                try {
                    if (start.await(2, java.util.concurrent.TimeUnit.SECONDS)
                            && ownership.acquire(token)) {
                        winners.incrementAndGet();
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } finally {
                    finished.countDown();
                }
            }, "decoder-owner-race-" + i).start();
        }

        assertTrue(ready.await(2, java.util.concurrent.TimeUnit.SECONDS));
        start.countDown();
        assertTrue(finished.await(2, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(1, winners.get());
    }

}
