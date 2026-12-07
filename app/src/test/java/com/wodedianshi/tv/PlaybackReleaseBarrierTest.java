package com.wodedianshi.tv;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class PlaybackReleaseBarrierTest {
    @Test public void waitsForEveryEngineAndForRegistrationToBeSealed() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket media3 = barrier.registerEngine();
        PlaybackReleaseBarrier.Ticket libVlc = barrier.registerEngine();
        final int[] calls = {0};
        barrier.whenComplete(() -> calls[0]++, () -> calls[0] += 100);

        media3.confirmReleased();
        assertEquals(PlaybackReleaseBarrier.State.COLLECTING, barrier.state());
        assertEquals(1, barrier.pendingEngineCount());
        assertEquals(0, calls[0]);

        barrier.seal();
        assertEquals(PlaybackReleaseBarrier.State.WAITING, barrier.state());
        assertEquals(0, calls[0]);

        libVlc.confirmReleased();
        assertEquals(PlaybackReleaseBarrier.State.RELEASED, barrier.state());
        assertEquals(0, barrier.pendingEngineCount());
        assertEquals(1, calls[0]);
    }

    @Test public void anyFailedEnginePermanentlyFailsClosed() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket media3 = barrier.registerEngine();
        PlaybackReleaseBarrier.Ticket libVlc = barrier.registerEngine();
        final int[] calls = {0};
        barrier.whenComplete(() -> calls[0]++, () -> calls[0] += 100);
        barrier.seal();

        media3.fail();
        assertEquals(PlaybackReleaseBarrier.State.FAILED, barrier.state());
        assertEquals(100, calls[0]);

        assertEquals(1, barrier.pendingEngineCount());
        libVlc.confirmReleased();
        assertEquals(PlaybackReleaseBarrier.State.FAILED, barrier.state());
        assertEquals(0, barrier.pendingEngineCount());
        assertEquals(100, calls[0]);
    }

    @Test public void duplicateTicketCompletionIsIgnored() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket ticket = barrier.registerEngine();
        final int[] calls = {0};
        barrier.whenComplete(() -> calls[0]++, () -> calls[0] += 100);
        barrier.seal();

        ticket.confirmReleased();
        ticket.fail();
        ticket.confirmReleased();
        assertEquals(PlaybackReleaseBarrier.State.RELEASED, barrier.state());
        assertEquals(1, calls[0]);
    }

    @Test public void emptyBarrierCompletesOnlyWhenSealed() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        final int[] calls = {0};
        barrier.whenComplete(() -> calls[0]++, () -> calls[0] += 100);
        assertEquals(PlaybackReleaseBarrier.State.COLLECTING, barrier.state());
        barrier.seal();
        assertEquals(PlaybackReleaseBarrier.State.RELEASED, barrier.state());
        assertEquals(1, calls[0]);
    }

    @Test public void callbacksMayBeRegisteredAfterTerminalResult() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        barrier.seal();
        final int[] calls = {0};
        barrier.whenComplete(() -> calls[0]++, () -> calls[0] += 100);
        assertEquals(1, calls[0]);
    }

    @Test(expected = IllegalStateException.class)
    public void cannotRegisterEngineAfterSeal() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        barrier.seal();
        barrier.registerEngine();
    }

    @Test(expected = IllegalStateException.class)
    public void callbacksCanOnlyBeRegisteredOnce() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        barrier.whenComplete(null, null);
        barrier.whenComplete(null, null);
    }
    @Test public void failureBeforeCallbackRegistrationStillDispatchesFailureOnce() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket ticket = barrier.registerEngine();
        barrier.seal();
        ticket.fail();

        final int[] calls = {0};
        barrier.whenComplete(() -> calls[0]++, () -> calls[0] += 100);
        ticket.confirmReleased();
        ticket.fail();

        assertEquals(PlaybackReleaseBarrier.State.FAILED, barrier.state());
        assertEquals(100, calls[0]);
    }

    @Test public void failureCallbackIsNotDispatchedBeforeBarrierIsSealedWhenNoEngineFailed() {
        PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        PlaybackReleaseBarrier.Ticket ticket = barrier.registerEngine();
        final int[] calls = {0};
        barrier.whenComplete(() -> calls[0]++, () -> calls[0] += 100);

        ticket.confirmReleased();
        assertEquals(0, calls[0]);
        assertEquals(PlaybackReleaseBarrier.State.COLLECTING, barrier.state());

        barrier.seal();
        assertEquals(1, calls[0]);
        assertEquals(PlaybackReleaseBarrier.State.RELEASED, barrier.state());
    }


    @Test public void concurrentEnginesFailureAlwaysDominatesSuccess() throws Exception {
        final PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        final PlaybackReleaseBarrier.Ticket successful = barrier.registerEngine();
        final PlaybackReleaseBarrier.Ticket failed = barrier.registerEngine();
        final AtomicInteger callbacks = new AtomicInteger();
        barrier.whenComplete(() -> callbacks.incrementAndGet(),
                () -> callbacks.addAndGet(100));
        barrier.seal();

        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(2);
        Thread successThread = new Thread(() -> {
            try {
                start.await();
                successful.confirmReleased();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });
        Thread failureThread = new Thread(() -> {
            try {
                start.await();
                failed.fail();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });
        successThread.start();
        failureThread.start();
        start.countDown();
        done.await();

        assertEquals(PlaybackReleaseBarrier.State.FAILED, barrier.state());
        assertEquals(0, barrier.pendingEngineCount());
        assertEquals(100, callbacks.get());
    }

    @Test public void concurrentTicketCompletionDispatchesExactlyOneTerminalCallback() throws Exception {
        final PlaybackReleaseBarrier barrier = new PlaybackReleaseBarrier();
        final PlaybackReleaseBarrier.Ticket ticket = barrier.registerEngine();
        final AtomicInteger callbacks = new AtomicInteger();
        barrier.whenComplete(() -> callbacks.incrementAndGet(),
                () -> callbacks.addAndGet(100));
        barrier.seal();

        final int workers = 16;
        final CountDownLatch ready = new CountDownLatch(workers);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(workers);
        for (int i = 0; i < workers; i++) {
            final boolean fail = (i % 2) == 0;
            new Thread(() -> {
                ready.countDown();
                try {
                    start.await();
                    if (fail) ticket.fail();
                    else ticket.confirmReleased();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }).start();
        }
        ready.await();
        start.countDown();
        done.await();

        assertTrue(barrier.state() == PlaybackReleaseBarrier.State.RELEASED
                || barrier.state() == PlaybackReleaseBarrier.State.FAILED);
        assertEquals(0, barrier.pendingEngineCount());
        assertTrue(callbacks.get() == 1 || callbacks.get() == 100);
    }

}
