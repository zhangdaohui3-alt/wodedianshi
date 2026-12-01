package com.wodedianshi.tv.resilience;

/**
 * Event-driven playback health gate. READY alone is deliberately insufficient:
 * a session must render a frame and advance its playback clock, and may require
 * audio output when the media is expected to contain audio.
 *
 * All events are scoped to an immutable session key so late callbacks from an
 * obsolete player cannot make a newer session appear healthy.
 */
public final class PlaybackHealthGate {
    public static final class SessionKey {
        public final long generation;
        public final String mediaId;

        public SessionKey(long generation, String mediaId) {
            if (generation < 0L || mediaId == null || mediaId.trim().isEmpty()) {
                throw new IllegalArgumentException("generation and mediaId are required");
            }
            this.generation = generation;
            this.mediaId = mediaId;
        }

        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof SessionKey)) return false;
            SessionKey that = (SessionKey) other;
            return generation == that.generation && mediaId.equals(that.mediaId);
        }

        @Override public int hashCode() {
            return 31 * Long.valueOf(generation).hashCode() + mediaId.hashCode();
        }
    }

    private SessionKey current;
    private boolean firstFrame;
    private boolean clockAdvanced;
    private boolean audioRequired;
    private boolean audioOutput;
    private long lastClockPosition = Long.MIN_VALUE;
    private long healthySinceNanos;

    /** Starts a fresh evidence window. Old-session callbacks are ignored. */
    public synchronized void begin(SessionKey session, boolean requireAudio) {
        if (session == null) throw new IllegalArgumentException("session is required");
        current = session;
        audioRequired = requireAudio;
        resetEvidence();
        notifyAll();
    }

    public synchronized boolean onFirstFrame(SessionKey session) {
        if (!isCurrent(session)) return false;
        firstFrame = true;
        refreshHealthWindow();
        notifyAll();
        return true;
    }

    /** A second distinct clock position is required; READY without progression fails. */
    public synchronized boolean onPlaybackPosition(SessionKey session, long positionMillis) {
        if (!isCurrent(session)) return false;
        if (lastClockPosition != Long.MIN_VALUE && positionMillis > lastClockPosition) {
            clockAdvanced = true;
        }
        if (lastClockPosition == Long.MIN_VALUE || positionMillis > lastClockPosition) {
            lastClockPosition = positionMillis;
        }
        refreshHealthWindow();
        notifyAll();
        return true;
    }

    public synchronized boolean onAudioOutput(SessionKey session, boolean audible) {
        if (!isCurrent(session)) return false;
        audioOutput = audible;
        refreshHealthWindow();
        notifyAll();
        return true;
    }

    /** Waits on events, not a polling loop. Interruption is propagated to the caller. */
    public synchronized boolean awaitHealthy(SessionKey session, long stableWindowMillis,
            long timeoutMillis) throws InterruptedException {
        if (stableWindowMillis < 0L || timeoutMillis < 0L) {
            throw new IllegalArgumentException("wait durations must not be negative");
        }
        if (!isCurrent(session)) return false;
        final long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        for (;;) {
            if (!isCurrent(session)) return false;
            refreshHealthWindow();
            if (isHealthy()) {
                long stableFor = System.nanoTime() - healthySinceNanos;
                if (stableFor >= stableWindowMillis * 1_000_000L) return true;
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) return false;
            long waitNanos = remaining;
            if (isHealthy()) {
                long stableRemaining = stableWindowMillis * 1_000_000L
                        - (System.nanoTime() - healthySinceNanos);
                waitNanos = Math.min(waitNanos, Math.max(1L, stableRemaining));
            }
            long millis = waitNanos / 1_000_000L;
            int nanos = (int) (waitNanos % 1_000_000L);
            wait(millis, nanos);
        }
    }

    public synchronized boolean isCurrent(SessionKey session) {
        return current != null && current.equals(session);
    }

    private boolean isHealthy() {
        return firstFrame && clockAdvanced && (!audioRequired || audioOutput);
    }

    private void refreshHealthWindow() {
        if (isHealthy()) {
            if (healthySinceNanos == 0L) healthySinceNanos = System.nanoTime();
        } else {
            healthySinceNanos = 0L;
        }
    }

    private void resetEvidence() {
        firstFrame = false;
        clockAdvanced = false;
        audioOutput = false;
        lastClockPosition = Long.MIN_VALUE;
        healthySinceNanos = 0L;
    }
}
