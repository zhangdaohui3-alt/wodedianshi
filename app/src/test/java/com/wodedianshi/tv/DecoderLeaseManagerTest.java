package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class DecoderLeaseManagerTest {
    @Test public void productionAccessorReturnsOneProcessManager() {
        assertSame(DecoderLeaseManager.process(), DecoderLeaseManager.process());
    }

    @Test public void rejectsDuplicateClaimBySamePlayerInstance() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object playerLease = new Object();
        assertTrue(manager.tryAcquire(playerLease));
        assertFalse(manager.tryAcquire(playerLease));
        assertEquals(DecoderLeaseManager.State.OWNED, manager.state());
    }

    @Test public void rejectsSecondPlayerEvenWhenItBelongsToSameActivity() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object activityToken = new Object();
        Object livePlayerLease = new Object();
        Object vodPlayerLease = new Object();
        assertNotSame(activityToken, livePlayerLease);
        assertNotSame(activityToken, vodPlayerLease);
        assertTrue(manager.tryAcquire(livePlayerLease));
        assertFalse(manager.tryAcquire(vodPlayerLease));
        assertFalse(manager.isOwnedBy(vodPlayerLease));
    }

    @Test public void constructionFailureCanCancelOnlyUnstartedLease() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object failedConstruction = new Object();
        Object nextPlayer = new Object();
        assertTrue(manager.tryAcquire(failedConstruction));
        assertTrue(manager.cancelUnstarted(failedConstruction));
        assertEquals(DecoderLeaseManager.State.IDLE, manager.state());
        assertFalse(manager.cancelUnstarted(failedConstruction));
        assertTrue(manager.tryAcquire(nextPlayer));
        assertTrue(manager.isOwnedBy(nextPlayer));
    }

    @Test public void cannotCancelLeaseOnceReleaseHasStarted() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object player = new Object();
        assertTrue(manager.tryAcquire(player));
        assertTrue(manager.beginRelease(player));
        assertFalse(manager.cancelUnstarted(player));
        assertEquals(DecoderLeaseManager.State.RELEASING, manager.state());
    }

    @Test public void staleLeaseCannotReleaseOrQuarantineNewOwner() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object oldLease = new Object();
        Object newLease = new Object();
        assertTrue(manager.tryAcquire(oldLease));
        assertTrue(manager.beginRelease(oldLease));
        assertTrue(manager.confirmRelease(oldLease));
        assertTrue(manager.tryAcquire(newLease));
        assertFalse(manager.beginRelease(oldLease));
        assertFalse(manager.confirmRelease(oldLease));
        assertFalse(manager.failRelease(oldLease));
        assertTrue(manager.isOwnedBy(newLease));
        assertEquals(DecoderLeaseManager.State.OWNED, manager.state());
    }

    @Test public void releasingLeaseBlocksNewAcquisitionUntilConfirmed() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object oldLease = new Object();
        Object nextLease = new Object();
        assertTrue(manager.tryAcquire(oldLease));
        assertTrue(manager.beginRelease(oldLease));
        assertEquals(DecoderLeaseManager.State.RELEASING, manager.state());
        assertFalse(manager.tryAcquire(nextLease));
        assertFalse(manager.beginRelease(oldLease));
        assertTrue(manager.confirmRelease(oldLease));
        assertTrue(manager.tryAcquire(nextLease));
    }

    @Test public void uncertainReleasePermanentlyQuarantinesManager() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object oldLease = new Object();
        Object nextLease = new Object();
        assertTrue(manager.tryAcquire(oldLease));
        assertTrue(manager.beginRelease(oldLease));
        assertTrue(manager.failRelease(oldLease));
        assertEquals(DecoderLeaseManager.State.QUARANTINED, manager.state());
        assertFalse(manager.confirmRelease(oldLease));
        assertFalse(manager.tryAcquire(oldLease));
        assertFalse(manager.tryAcquire(nextLease));
    }

    @Test public void recreatedActivityCannotAcquireBeforeOldPlayerRelease() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object oldActivityPlayer = new Object();
        Object recreatedActivityPlayer = new Object();
        assertTrue(manager.tryAcquire(oldActivityPlayer));
        assertFalse(manager.tryAcquire(recreatedActivityPlayer));
        assertTrue(manager.beginRelease(oldActivityPlayer));
        assertTrue(manager.confirmRelease(oldActivityPlayer));
        assertTrue(manager.tryAcquire(recreatedActivityPlayer));
    }

    @Test public void concurrentPlayerClaimsHaveExactlyOneWinner() throws Exception {
        final DecoderLeaseManager manager = new DecoderLeaseManager();
        final Object first = new Object();
        final Object second = new Object();
        final java.util.concurrent.CountDownLatch start =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger accepted =
                new java.util.concurrent.atomic.AtomicInteger();
        Thread a = new Thread(() -> {
            await(start);
            if (manager.tryAcquire(first)) accepted.incrementAndGet();
        });
        Thread b = new Thread(() -> {
            await(start);
            if (manager.tryAcquire(second)) accepted.incrementAndGet();
        });
        a.start();
        b.start();
        start.countDown();
        a.join();
        b.join();
        assertEquals(1, accepted.get());
        assertTrue(manager.isOwnedBy(first) || manager.isOwnedBy(second));
    }

    @Test public void confirmationAndFailureAreMutuallyExclusive() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object confirmedLease = new Object();
        assertTrue(manager.tryAcquire(confirmedLease));
        assertTrue(manager.beginRelease(confirmedLease));
        assertTrue(manager.confirmRelease(confirmedLease));
        assertFalse(manager.failRelease(confirmedLease));
        assertEquals(DecoderLeaseManager.State.IDLE, manager.state());

        Object failedLease = new Object();
        assertTrue(manager.tryAcquire(failedLease));
        assertTrue(manager.beginRelease(failedLease));
        assertTrue(manager.failRelease(failedLease));
        assertFalse(manager.confirmRelease(failedLease));
        assertFalse(manager.failRelease(failedLease));
        assertEquals(DecoderLeaseManager.State.QUARANTINED, manager.state());
    }

    @Test public void rejectsRepeatedReleaseStart() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object lease = new Object();
        assertTrue(manager.tryAcquire(lease));
        assertTrue(manager.beginRelease(lease));
        assertFalse(manager.beginRelease(lease));
        assertEquals(DecoderLeaseManager.State.RELEASING, manager.state());
    }

    @Test public void rejectsNullLeaseForEveryTransition() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        assertFalse(manager.tryAcquire(null));
        assertFalse(manager.cancelUnstarted(null));
        assertFalse(manager.beginRelease(null));
        assertFalse(manager.confirmRelease(null));
        assertFalse(manager.failRelease(null));
        assertFalse(manager.isOwnedBy(null));
        assertEquals(DecoderLeaseManager.State.IDLE, manager.state());
    }

    @Test public void confirmedReleaseAllowsExactlyOneNextOwner() {
        DecoderLeaseManager manager = new DecoderLeaseManager();
        Object oldLease = new Object();
        Object nextLease = new Object();
        Object competingLease = new Object();
        assertTrue(manager.tryAcquire(oldLease));
        assertTrue(manager.beginRelease(oldLease));
        assertTrue(manager.confirmRelease(oldLease));
        assertTrue(manager.tryAcquire(nextLease));
        assertFalse(manager.tryAcquire(competingLease));
        assertTrue(manager.isOwnedBy(nextLease));
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
