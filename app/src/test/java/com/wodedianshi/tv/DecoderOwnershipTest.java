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

    @Test public void quarantineStateIsTheSingleAdmissionSourceOfTruth() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object activity = new Object();
        assertFalse(ownership.isQuarantined());
        assertTrue(ownership.acquire(activity));
        assertTrue(ownership.quarantine(activity, ownership.generation()));
        assertTrue(ownership.isQuarantined());
        assertFalse(ownership.availableTo(activity));
    }

    @Test public void uncertainReleaseRemainsQuarantined() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object first = new Object(), next = new Object();
        assertTrue(ownership.acquire(first));
        long generation = ownership.generation();
        assertTrue(ownership.quarantine(first, generation));
        ownership.release(first);
        assertFalse(ownership.acquire(next));
        assertFalse(ownership.acquire(first));
        assertFalse(ownership.availableTo(next));
    }

    @Test public void staleActivityCannotQuarantineNewOwner() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object first = new Object(), next = new Object();
        assertTrue(ownership.acquire(first));
        ownership.release(first);
        assertTrue(ownership.acquire(next));
        assertFalse(ownership.quarantine(first));
        assertTrue(ownership.availableTo(next));
    }

    @Test public void stalePlayerInSameActivityCannotQuarantineNewLease() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object activity = new Object();
        assertTrue(ownership.acquire(activity));
        long oldPlayerGeneration = ownership.generation();
        ownership.release(activity);
        assertTrue(ownership.acquire(activity));
        long newPlayerGeneration = ownership.generation();
        assertNotEquals(oldPlayerGeneration, newPlayerGeneration);
        assertFalse(ownership.quarantine(activity, oldPlayerGeneration));
        assertTrue(ownership.isCurrent(activity, newPlayerGeneration));
        assertTrue(ownership.availableTo(activity));
    }

    @Test public void currentPlayerReleaseUncertaintyStillQuarantines() {
        DecoderOwnership ownership = new DecoderOwnership();
        Object activity = new Object();
        assertTrue(ownership.acquire(activity));
        long generation = ownership.generation();
        assertTrue(ownership.quarantine(activity, generation));
        assertFalse(ownership.acquire(activity));
    }

    @Test public void unownedReleaseUncertaintyStillQuarantinesProcess() {
        DecoderOwnership ownership = new DecoderOwnership();
        assertTrue(ownership.quarantine(new Object()));
        assertFalse(ownership.acquire(new Object()));
    }
    @Test public void concurrentActivitiesCannotBothAcquireLease() throws Exception {
        final DecoderOwnership ownership = new DecoderOwnership();
        final Object first = new Object(), second = new Object();
        final java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger acquired = new java.util.concurrent.atomic.AtomicInteger();
        Thread a = new Thread(() -> {
            try { start.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            if (ownership.acquire(first)) acquired.incrementAndGet();
        });
        Thread b = new Thread(() -> {
            try { start.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            if (ownership.acquire(second)) acquired.incrementAndGet();
        });
        a.start(); b.start(); start.countDown(); a.join(); b.join();
        assertEquals(1, acquired.get());
        assertFalse(ownership.availableTo(first) && ownership.availableTo(second));
    }

}
