package com.wodedianshi.tv;

/** Pure timing decisions used by the live playback watchdog. */
public final class PlaybackRecoveryPolicy {
    private PlaybackRecoveryPolicy() {}

    /** Ordered recovery for a silent live freeze; callers execute the returned action. */
    public enum SilentFreezeAction {
        RETRY_SAME_SOURCE,
        SWITCH_ENGINE,
        NEXT_SOURCE
    }

    /**
     * One bounded same-source retry is allowed before trying the independent
     * decoder. Once that engine has already been attempted for this source,
     * move on instead of cycling between the same recovery actions.
     */
    public static SilentFreezeAction decideSilentFreezeAction(
            int sameSourceRecoveryCount, boolean libVlcAttemptedForSource) {
        if (sameSourceRecoveryCount < 0) {
            throw new IllegalArgumentException("recovery count must not be negative");
        }
        // Engine-attempt state is authoritative even when another recovery
        // entry point has reset the same-source retry counter.
        if (libVlcAttemptedForSource) return SilentFreezeAction.NEXT_SOURCE;
        if (sameSourceRecoveryCount == 0) return SilentFreezeAction.RETRY_SAME_SOURCE;
        if (sameSourceRecoveryCount == 1) return SilentFreezeAction.SWITCH_ENGINE;
        return SilentFreezeAction.NEXT_SOURCE;
    }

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
