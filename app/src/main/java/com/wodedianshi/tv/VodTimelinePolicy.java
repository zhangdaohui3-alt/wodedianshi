package com.wodedianshi.tv;

/**
 * Overflow-safe conversion between millisecond playback timelines and the
 * 0..1000 progress scale used by the Android TV seek bar.
 */
public final class VodTimelinePolicy {
    private static final int PROGRESS_MAX = 1000;

    private VodTimelinePolicy() {}

    /** Never replace a completed history or a pending resume with a stale
     * engine timeline. Explicit user seeks/replays clear the pending checkpoint. */
    public static boolean shouldSaveHistory(boolean ended, boolean hasBackend,
            long pendingResumeMs, long positionMs, long durationMs) {
        if (ended || !hasBackend) return false;
        if (pendingResumeMs <= 0L) return true;
        return durationMs > 0L && positionMs >= Math.min(pendingResumeMs, durationMs);
    }

    /** Preserve an unfulfilled resume, but never resurrect the original start
     * position after an explicit seek has cleared that pending checkpoint. */
    static long fallbackResumePosition(long pendingResumeMs, long currentPositionMs, long durationMs) {
        if (shouldSaveHistory(false, true, pendingResumeMs, currentPositionMs, durationMs))
            return Math.max(0L, currentPositionMs);
        return Math.max(pendingResumeMs, currentPositionMs);
    }

    /** Unknown engine duration is not evidence that the same media lost
     * its known timeline. A different route must establish its own duration. */
    static long historyDuration(long measured,long previous,boolean sameRoute) {
        return measured>0L?measured:sameRoute?Math.max(0L,previous):0L;
    }

    public static long clampPosition(long positionMs, long durationMs) {
        if (durationMs <= 0L) return 0L;
        return Math.max(0L, Math.min(durationMs, positionMs));
    }

    public static long addAndClamp(long positionMs, long deltaMs, long durationMs) {
        if (durationMs <= 0L) return 0L;
        long base = clampPosition(positionMs, durationMs);
        long target;
        if (deltaMs > 0L && base > Long.MAX_VALUE - deltaMs) {
            target = Long.MAX_VALUE;
        } else if (deltaMs < 0L && base < Long.MIN_VALUE - deltaMs) {
            target = Long.MIN_VALUE;
        } else {
            target = base + deltaMs;
        }
        return clampPosition(target, durationMs);
    }

    public static int toProgress(long positionMs, long durationMs) {
        if (durationMs <= 0L) return 0;
        long position = clampPosition(positionMs, durationMs);
        return (int) Math.max(0L, Math.min(PROGRESS_MAX,
                Math.round(((double) position / (double) durationMs) * PROGRESS_MAX)));
    }

    public static long fromProgress(int progress, long durationMs) {
        if (durationMs <= 0L) return 0L;
        int bounded = Math.max(0, Math.min(PROGRESS_MAX, progress));
        // Decompose duration to avoid durationMs * progress overflow.
        return (durationMs / PROGRESS_MAX) * bounded
                + ((durationMs % PROGRESS_MAX) * bounded) / PROGRESS_MAX;
    }
}
