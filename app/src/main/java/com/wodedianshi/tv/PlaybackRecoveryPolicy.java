package com.wodedianshi.tv;

/** Pure timing decisions used by the live playback watchdog. */
public final class PlaybackRecoveryPolicy {
    private PlaybackRecoveryPolicy() {}

    /** Treats meaningful movement in either direction as clock activity (seek/live-window reposition). */
    public static boolean hasTimelineMoved(long previousPositionMs, long currentPositionMs,
                                           long movementThresholdMs) {
        if (movementThresholdMs < 0L) throw new IllegalArgumentException("movement threshold must not be negative");
        if (previousPositionMs < 0L || currentPositionMs < 0L) return true;
        long distance = currentPositionMs >= previousPositionMs
                ? currentPositionMs - previousPositionMs
                : previousPositionMs - currentPositionMs;
        return distance > movementThresholdMs;
    }

    public static boolean isTimelineStalled(long nowMs, long lastAdvanceAtMs, long timeoutMs) {
        return timeoutMs > 0L && lastAdvanceAtMs > 0L
                && nowMs >= lastAdvanceAtMs
                && nowMs - lastAdvanceAtMs >= timeoutMs;
    }

    public static boolean isVideoOutputStalled(boolean videoTrackSelected,
                                                boolean firstFrameRendered,
                                                long videoTrackSelectedAtMs,
                                                long lastVideoFrameActivityAtMs,
                                                long nowMs,
                                                long timeoutMs) {
        if (!videoTrackSelected || timeoutMs <= 0L || nowMs < 0L) return false;
        long reference = firstFrameRendered ? lastVideoFrameActivityAtMs : videoTrackSelectedAtMs;
        return reference > 0L && nowMs >= reference && nowMs - reference >= timeoutMs;
    }
}
