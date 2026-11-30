package com.wodedianshi.tv;

/**
 * Pure admission rules for a live Media3 -> LibVLC fallback.
 *
 * Keep user/session eligibility separate from native-resource availability:
 * a fallback must pass both gates, in that order, before allocating another engine.
 */
public final class PlaybackFallbackAdmissionPolicy {
    private PlaybackFallbackAdmissionPolicy() {}

    /** Reject fallback outside an active, unlocked live session with a usable source. */
    public static boolean canBegin(boolean playbackLocked, boolean vodMode,
            boolean activityStarted, boolean alreadyAttempted, boolean hasChannel,
            boolean hasSource) {
        return !playbackLocked && !vodMode && activityStarted && !alreadyAttempted
                && hasChannel && hasSource;
    }

    /**
     * A previous engine must be completely retired before another native engine
     * can be acquired. Any uncertain or in-flight teardown fails closed.
     */
    public static boolean canAcquireAfterRelease(boolean releaseUnconfirmed,
            boolean releaseInProgress, int pendingTeardowns) {
        return !releaseUnconfirmed && !releaseInProgress && pendingTeardowns == 0;
    }
}
