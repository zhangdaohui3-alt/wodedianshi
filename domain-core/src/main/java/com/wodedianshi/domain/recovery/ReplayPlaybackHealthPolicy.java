package com.wodedianshi.domain.recovery;

/**
 * Pure replay health decision. The Android playback owner supplies observations;
 * this policy never owns a timer, player, source, or recovery coordinator.
 */
public final class ReplayPlaybackHealthPolicy {
    private ReplayPlaybackHealthPolicy() {}

    public enum Failure {
        NONE,
        STARTUP_TIMEOUT,
        PLAYBACK_STALLED,
        BUFFERING_TIMEOUT
    }

    public static Failure evaluate(boolean firstFrameSeen, boolean playWhenReady,
            boolean buffering, boolean ready, long nowElapsedMs, long startedElapsedMs,
            long lastProgressElapsedMs, long startupTimeoutMs, long stallTimeoutMs,
            long bufferingTimeoutMs) {
        if (!playWhenReady) return Failure.NONE;
        long startupAge = Math.max(0L, nowElapsedMs - startedElapsedMs);
        long noProgress = Math.max(0L, nowElapsedMs - lastProgressElapsedMs);
        if (!firstFrameSeen)
            return startupAge >= startupTimeoutMs ? Failure.STARTUP_TIMEOUT : Failure.NONE;
        if (buffering && noProgress >= bufferingTimeoutMs)
            return Failure.BUFFERING_TIMEOUT;
        if (ready && noProgress >= stallTimeoutMs)
            return Failure.PLAYBACK_STALLED;
        return Failure.NONE;
    }
}
