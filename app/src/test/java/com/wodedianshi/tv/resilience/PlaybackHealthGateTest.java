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

    @Test public void enablingAudioRequirementWaitsForRealAudioOutput() throws Exception {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(12, "replay-audio");
        gate.begin(key, false);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100);
        gate.onPlaybackPosition(key, 200);
        assertTrue(gate.isHealthyFor(key, 0));

        assertTrue(gate.setAudioRequired(key, true));
        assertFalse(gate.isHealthyFor(key, 0));
        gate.onAudioOutput(key, true);
        assertTrue(gate.isHealthyFor(key, 0));
    }

    @Test public void audioCodecOrSinkFailureRequiresFreshOutputEvidence() {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(15, "audio-loss");
        gate.begin(key, true);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100);
        gate.onPlaybackPosition(key, 200);
        gate.onAudioOutput(key, true);
        assertTrue(gate.isHealthyFor(key, 0));

        // Codec/sink failure revokes prior audio evidence. Video clock movement
        // alone must not make this audio-required replay healthy again.
        gate.onAudioOutput(key, false);
        gate.onPlaybackPosition(key, 300);
        assertFalse(gate.isHealthyFor(key, 0));
        gate.onAudioOutput(key, true);
        assertTrue(gate.isHealthyFor(key, 0));
    }

    @Test public void audioRequirementCannotBeChangedByStaleSession() {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey oldKey = new PlaybackHealthGate.SessionKey(13, "old-replay");
        PlaybackHealthGate.SessionKey currentKey = new PlaybackHealthGate.SessionKey(14, "current-replay");
        gate.begin(currentKey, false);

        assertFalse(gate.setAudioRequired(oldKey, true));
        gate.onFirstFrame(currentKey);
        gate.onPlaybackPosition(currentKey, 100);
        gate.onPlaybackPosition(currentKey, 200);
        assertTrue(gate.isHealthyFor(currentKey, 0));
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

    @Test public void backwardSeekRefreshesClockLivenessDeadline() {
        java.util.concurrent.atomic.AtomicLong clock =
                new java.util.concurrent.atomic.AtomicLong(1_000_000L);
        PlaybackHealthGate gate = new PlaybackHealthGate(clock::get);
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(11, "backward-seek");
        gate.begin(key, false, 25);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 1000);
        gate.onPlaybackPosition(key, 1100);
        assertTrue(gate.isHealthyFor(key, 0));

        // A seek moves the media clock backwards; subsequent playback must count
        // as fresh movement rather than waiting to catch up to the old position.
        clock.addAndGet(26_000_000L);
        assertFalse(gate.isHealthyFor(key, 0));
        gate.onPlaybackPosition(key, 900);
        assertTrue(gate.isHealthyFor(key, 0));
        clock.addAndGet(10_000_000L);
        gate.onPlaybackPosition(key, 950);
        assertTrue(gate.isHealthyFor(key, 0));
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

        // Elapsed wall time alone cannot prove that playback kept moving.
        assertFalse(gate.awaitHealthy(key, 15, 40));

        java.util.concurrent.atomic.AtomicReference<Boolean> recovered =
                new java.util.concurrent.atomic.AtomicReference<>(false);
        Thread waiter = new Thread(() -> {
            try { recovered.set(gate.awaitHealthy(key, 15, 200)); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }, "health-window-test");
        waiter.start();
        Thread.sleep(20);
        gate.onPlaybackPosition(key, 300);
        Thread.sleep(20);
        gate.onPlaybackPosition(key, 400);
        waiter.join(500);
        assertFalse(waiter.isAlive());
        assertTrue(recovered.get());
        gate.onAudioOutput(key, false); // ignored because this session does not require audio
        assertTrue(gate.awaitHealthy(key, 0, 10));
    }


    @Test public void replayAudioInterruptionRestartsTheEntireStableHealthWindow() {
        java.util.concurrent.atomic.AtomicLong clock =
                new java.util.concurrent.atomic.AtomicLong(1_000_000L);
        PlaybackHealthGate gate = new PlaybackHealthGate(clock::get);
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(17, "replay-audio-window");
        gate.begin(key, true, 1_000L);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100L);
        gate.onPlaybackPosition(key, 200L);
        gate.onAudioOutput(key, true);

        clock.addAndGet(60_000_000L);
        gate.onPlaybackPosition(key, 300L);
        assertTrue(gate.isHealthyFor(key, 50L));

        // A single stalled/unknown audio sample revokes health immediately.
        gate.onAudioOutput(key, false);
        assertFalse(gate.isHealthyFor(key, 0L));
        clock.addAndGet(500_000_000L);
        assertFalse(gate.isHealthyFor(key, 0L));

        // Recovery starts a new window; old healthy time cannot be reused.
        gate.onAudioOutput(key, true);
        gate.onPlaybackPosition(key, 400L);
        clock.addAndGet(49_000_000L);
        gate.onPlaybackPosition(key, 500L);
        assertFalse(gate.isHealthyFor(key, 50L));
        clock.addAndGet(1_000_000L);
        gate.onPlaybackPosition(key, 600L);
        assertTrue(gate.isHealthyFor(key, 50L));
    }

    @Test public void replayFallbackRequiresAudioUntilPostPlayingTrackInspection() {
        PlaybackHealthGate gate = new PlaybackHealthGate();
        PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(16, "replay-vlc-audio-probe");
        // A native track query made before VLC reports Playing may return zero
        // while media metadata is still being parsed. Do not accept video-only yet.
        gate.begin(key, true);
        gate.onFirstFrame(key);
        gate.onPlaybackPosition(key, 100);
        gate.onPlaybackPosition(key, 200);
        assertFalse(gate.isHealthyFor(key, 0));

        // Only the later, post-Playing inspection may confirm a genuine
        // video-only stream and remove the audio requirement.
        assertTrue(gate.setAudioRequired(key, false));
        assertTrue(gate.isHealthyFor(key, 0));
    }
}
