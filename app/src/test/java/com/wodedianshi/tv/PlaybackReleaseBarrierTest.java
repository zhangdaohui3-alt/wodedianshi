package com.wodedianshi.tv;

import org.junit.Test;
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

}
