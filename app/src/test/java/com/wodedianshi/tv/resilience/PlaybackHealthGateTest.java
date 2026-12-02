package com.wodedianshi.tv.resilience;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackHealthGateTest {
    @Test public void readyEquivalentWithoutFrameOrClockProgressIsNotHealthy() throws Exception {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(1, "cctv1");
        gate.begin(key, false);
        gate.onPlaybackPosition(key, 1000);
        assertFalse(gate.awaitHealthy(key, 0, 1));
    }

    @Test public void requiresFrameClockProgressAndOptionalAudio() throws Exception {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(2, "cctv2");
        gate.begin(key, true);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 1000);
        gate.onPlaybackPosition(key, 1100);
        assertFalse(gate.awaitHealthy(key, 0, 1));
        gate.onAudioOutput(key, true);
        assertTrue(gate.awaitHealthy(key, 0, 100));
    }

    @Test public void nonBlockingHealthQueryExpiresWhenClockStops() throws Exception {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(10, "clock-stop");
        gate.begin(key, false, 25);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100);
        gate.onPlaybackPosition(key, 200);
        assertTrue(gate.isHealthyFor(key, 0));
        Thread.sleep(40);
        assertFalse(gate.isHealthyFor(key, 0));
    }

    @Test public void clockMustKeepAdvancingThroughoutStableWindow() throws Exception {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(8, "frozen");
        gate.begin(key, false, 25);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100);
        gate.onPlaybackPosition(key, 200);
        // Earlier frame/clock evidence must expire if the clock stops moving.
        assertFalse(gate.awaitHealthy(key, 60, 120));
    }

    @Test public void freshClockProgressCanRestoreHealthAfterAStall() throws Exception {
        java.util.concurrent.atomic.AtomicLong clock =
                new java.util.concurrent.atomic.AtomicLong(1_000_000L);
        PlaybackHealthGate gate = new PlaybackHealthGate(clock::get);
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(9, "recovered");
        gate.begin(key, false, 25);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100);
        gate.onPlaybackPosition(key, 200);
        assertTrue(gate.isHealthyFor(key, 0));
        clock.addAndGet(26_000_000L);
        assertFalse(gate.isHealthyFor(key, 0));
        gate.onPlaybackPosition(key, 300);
        assertTrue(gate.isHealthyFor(key, 0));
    }


    @Test public void backwardSeekCountsAsClockMovementAndRefreshesLiveness() {
        java.util.concurrent.atomic.AtomicLong clock =
                new java.util.concurrent.atomic.AtomicLong(1_000_000L);
        PlaybackHealthGate gate = new PlaybackHealthGate(clock::get);
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(11, "seek-backward");
        gate.begin(key, false, 25);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 10_000);
        gate.onPlaybackPosition(key, 10_500);
        clock.addAndGet(20_000_000L);
        // A seek to an earlier position is still real playback-clock movement.
        gate.onPlaybackPosition(key, 2_000);
        assertTrue(gate.isHealthyFor(key, 0));
        clock.addAndGet(26_000_000L);
        assertFalse(gate.isHealthyFor(key, 0));
    }

    @Test public void staleCallbacksCannotContaminateNewSession() throws Exception {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey oldKey = new PlaybackHealthGate.SessionKey(3, "old");
        PlaybackHealthGate.SessionKey newKey = new PlaybackHealthGate.SessionKey(4, "new");
        gate.begin(oldKey, false);
        gate.begin(newKey, false);
        assertFalse(gate.onFirstFrame(oldKey));
        assertFalse(gate.onPlaybackPosition(oldKey, 100));
        assertFalse(gate.awaitHealthy(newKey, 0, 1));
        gate.onFirstFrame(newKey);
        gate.onPlaybackPosition(newKey, 100);
        gate.onPlaybackPosition(newKey, 200);
        assertTrue(gate.awaitHealthy(newKey, 0, 100));
    }

    @Test public void requiresContinuousStableWindow() throws Exception {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(5, "movie");
        gate.begin(key, false);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100);
        gate.onPlaybackPosition(key, 200);
        assertTrue(gate.awaitHealthy(key, 15, 200));
        gate.onAudioOutput(key, false); // ignored because this session does not require audio
        assertTrue(gate.awaitHealthy(key, 0, 10));
    }
}
