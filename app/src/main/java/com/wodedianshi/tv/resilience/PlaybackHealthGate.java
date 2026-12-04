package com.wodedianshi.tv.resilience;

import java.util.function.LongSupplier;

/**
 * Event-driven playback health gate. READY alone is deliberately insufficient:
 * a session must render a frame, keep advancing its playback clock, and may
 * require audio output when the media is expected to contain audio.
 *
 * All events are scoped to an immutable session key so late callbacks from an
 * obsolete player cannot make a newer session appear healthy.
 */
public final class PlaybackHealthGate {
    private static final long DEFAULT_CLOCK_SILENCE_TIMEOUT_MS = 10_000L;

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

    private final LongSupplier nanoTime;
    private SessionKey current;
    private boolean firstFrame;
    private boolean clockAdvanced;
    private boolean audioRequired;
    private boolean audioOutput;
    private long lastClockPosition = Long.MIN_VALUE;
    private long lastClockAdvanceNanos;
    private long maxClockSilenceNanos;
    private long healthySinceNanos;
    private boolean healthyWindowStarted;

    public PlaybackHealthGate() {
        this(System::nanoTime);
    }

    /** Injectable monotonic clock keeps timeout behavior deterministic in JVM tests. */
    public PlaybackHealthGate(LongSupplier nanoTime) {
        if (nanoTime == null) throw new IllegalArgumentException("nanoTime is required");
        this.nanoTime = nanoTime;
    }

    /** Starts a fresh evidence window with a conservative default clock timeout. */
    public synchronized void begin(SessionKey session, boolean requireAudio) {
        begin(session, requireAudio, DEFAULT_CLOCK_SILENCE_TIMEOUT_MS);
    }

    /**
     * Starts a fresh evidence window. A clock that stops advancing for longer
     * than maxClockSilenceMillis invalidates health even if earlier evidence exists.
     */
    public synchronized void begin(SessionKey session, boolean requireAudio,
            long maxClockSilenceMillis) {
        if (session == null) throw new IllegalArgumentException("session is required");
        if (maxClockSilenceMillis <= 0L) {
            throw new IllegalArgumentException("clock silence timeout must be positive");
        }
        current = session;
        audioRequired = requireAudio;
        maxClockSilenceNanos = maxClockSilenceMillis * 1_000_000L;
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

    /** Any distinct clock position, including a backward seek, proves timeline movement. */
    public synchronized boolean onPlaybackPosition(SessionKey session, long positionMillis) {
        if (!isCurrent(session)) return false;
        if (lastClockPosition == Long.MIN_VALUE || positionMillis != lastClockPosition) {
            if (lastClockPosition != Long.MIN_VALUE) clockAdvanced = true;
            lastClockPosition = positionMillis;
            lastClockAdvanceNanos = nanoTime.getAsLong();
        }
        refreshHealthWindow();
        notifyAll();
        return true;
    }

    /**
     * Updates whether this session's selected tracks require audible output.
     * Enabling the requirement clears earlier audio evidence so a prior silent
     * interval cannot satisfy the newly selected audio track.
     */
    public synchronized boolean setAudioRequired(SessionKey session, boolean required) {
        if (!isCurrent(session)) return false;
        if (audioRequired != required) {
            audioRequired = required;
            if (required) audioOutput = false;
            refreshHealthWindow();
            notifyAll();
        }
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
        final long stableWindowNanos = stableWindowMillis * 1_000_000L;
        final long deadline = nanoTime.getAsLong() + timeoutMillis * 1_000_000L;
        for (;;) {
            if (!isCurrent(session)) return false;
            long now = nanoTime.getAsLong();
            refreshHealthWindow(now);
            if (isHealthy(now)) {
                long stableFor = now - healthySinceNanos;
                long clockProgressFor = lastClockAdvanceNanos - healthySinceNanos;
                if (stableWindowNanos == 0L || (stableFor >= stableWindowNanos
                        && clockProgressFor >= stableWindowNanos)) return true;
            }
            long remaining = deadline - now;
            if (remaining <= 0L) return false;
            long waitNanos = remaining;
            if (isHealthy(now)) {
                long stableRemaining = stableWindowNanos - (now - healthySinceNanos);
                if (stableRemaining > 0L) {
                    waitNanos = Math.min(waitNanos, stableRemaining);
                }
                // Once the wall-clock stability window has elapsed, keep waiting
                // for a playback-position event at or beyond its end. Do not
                // accept a frozen timeline merely because its last update is
                // still inside the broader silence timeout.
                long clockRemaining = maxClockSilenceNanos - (now - lastClockAdvanceNanos);
                waitNanos = Math.min(waitNanos, Math.max(1L, clockRemaining));
            }
            long millis = waitNanos / 1_000_000L;
            int nanos = (int) (waitNanos % 1_000_000L);
            wait(millis, nanos);
        }
    }

    public synchronized boolean isCurrent(SessionKey session) {
        return current != null && current.equals(session);
    }

    /** Non-blocking health query for an existing watchdog or state reducer. */
    public synchronized boolean isHealthyFor(SessionKey session, long stableWindowMillis) {
        if (stableWindowMillis < 0L) {
            throw new IllegalArgumentException("stable window must not be negative");
        }
        if (!isCurrent(session)) return false;
        long now = nanoTime.getAsLong();
        refreshHealthWindow(now);
        long stableWindowNanos = stableWindowMillis * 1_000_000L;
        return isHealthy(now)
                && (stableWindowNanos == 0L || (now - healthySinceNanos >= stableWindowNanos
                && lastClockAdvanceNanos - healthySinceNanos >= stableWindowNanos));
    }

    private boolean isHealthy(long nowNanos) {
        return firstFrame && clockAdvanced
                && nowNanos - lastClockAdvanceNanos <= maxClockSilenceNanos
                && (!audioRequired || audioOutput);
    }

    private void refreshHealthWindow() {
        refreshHealthWindow(nanoTime.getAsLong());
    }

    private void refreshHealthWindow(long nowNanos) {
        if (isHealthy(nowNanos)) {
            if (!healthyWindowStarted) {
                healthySinceNanos = nowNanos;
                healthyWindowStarted = true;
            }
        } else {
            healthyWindowStarted = false;
        }
    }

    private void resetEvidence() {
        firstFrame = false;
        clockAdvanced = false;
        audioOutput = false;
        lastClockPosition = Long.MIN_VALUE;
        lastClockAdvanceNanos = 0L;
        healthySinceNanos = 0L;
        healthyWindowStarted = false;
    }
}
