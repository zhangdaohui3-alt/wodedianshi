package com.wodedianshi.tv;

/** Pure timing decisions used by the live playback watchdog. */
public final class PlaybackRecoveryPolicy {
    private PlaybackRecoveryPolicy() {}

    /** Treat a meaningful backward seek as timeline activity, not a frozen clock. */
    public static boolean hasTimelineProgress(long previousPositionMs, long currentPositionMs) {
        if (previousPositionMs < 0L) return true;
        if (currentPositionMs > previousPositionMs) {
            return currentPositionMs - previousPositionMs > 250L;
        }
        return currentPositionMs < previousPositionMs
                && previousPositionMs - currentPositionMs > 250L;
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
