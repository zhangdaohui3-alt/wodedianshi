package com.wodedianshi.tv;

public final class SourceQoeScoringPolicy {
    private SourceQoeScoringPolicy() {}


    /**
     * A source is eligible for a stable-play success only after an actual output
     * is confirmed. Video streams require Media3's rendered-first-frame event;
     * audio-only streams require a selected audio track and advancing audio.
     */
    public static boolean hasConfirmedOutputForStablePlay(boolean videoTrackPresent,
                                                           boolean firstFrameRendered,
                                                           boolean audioTrackSelected,
                                                           boolean audioPositionAdvancing) {
        return firstFrameRendered
                || (!videoTrackPresent && audioTrackSelected && audioPositionAdvancing);
    }

    /** Recency bonus for an actual rendered-first-frame or stable-play event. */
    public static double recentSuccessBonus(long lastFirstFrame, long lastStable, long nowMs) {
        long verifiedAt = SourceSuccessTimestampPolicy.latestVerifiedSuccess(
                lastFirstFrame, lastStable);
        if (verifiedAt <= 0L) return 0.0d;
        double ageHours = Math.max(0.0d, (nowMs - verifiedAt) / 3600000.0d);
        return Math.max(0.0d, 100.0d - ageHours * 4.0d);
    }

    /** Shared 30-day half-life for foreground and background source ranking. */
    public static double historyWeight(long updatedAt, long nowMs) {
        if (updatedAt <= 0L) return 0.12d;
        long ageMs = Math.max(0L, nowMs - updatedAt);
        double halfLifeMs = 30.0d * 24.0d * 60.0d * 60.0d * 1000.0d;
        return Math.max(0.12d, Math.pow(0.5d, ageMs / halfLifeMs));
    }

    /** Adds persisted warning counters without allowing integer overflow or negative history. */
    static int nonNegativeSaturatingSum(int first, int second, int third) {
        long total = (long) Math.max(0, first) + Math.max(0, second) + Math.max(0, third);
        return total >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
    }

    /** Returns the shared foreground/background QoE adjustment. */
    public static double adjustment(int attempts, int ready, int firstFrames,
                                    int stablePlays, int failures, int buffers,
                                    long averageReadyMs, long averageFirstFrameMs,
                                    int codecWarnings) {
        if (attempts <= 0) return 0.0d;
        double readyRate = rate(ready, attempts);
        double firstFrameRate = rate(firstFrames, attempts);
        double stableRate = rate(stablePlays, attempts);
        double failureRate = rate(failures, attempts);
        double bufferRate = rate(buffers, attempts);
        double codecWarningRate = Math.max(0.0d, codecWarnings) / (double) attempts;
        double readyPenalty = Math.min(120.0d, Math.max(0L, averageReadyMs) / 200.0d);
        double firstFramePenalty = Math.min(180.0d, Math.max(0L, averageFirstFrameMs) / 180.0d);
        double codecPenalty = Math.min(60.0d, codecWarningRate * 8.0d);
        // READY alone proves connection, not rendered television. Grant only
        // a small provisional reward for readiness without confirmed output.
        double outputRate = Math.max(firstFrameRate, stableRate);
        double confirmedReadyRate = Math.min(readyRate, outputRate);
        double readyReward = confirmedReadyRate * 450.0d
                + (readyRate - confirmedReadyRate) * 90.0d;
        // Repeated actual failures with no stable output must not be outweighed
        // by READY callbacks. Normalize by attempts and reduce this additional
        // penalty as stable evidence accumulates. Unobserved output is not failure.
        double failurePenalty = failureRate * (180.0d + 420.0d * (1.0d - stableRate));
        double bufferPenalty = Math.min(110.0d, bufferRate * 110.0d);
        return readyReward + firstFrameRate * 450.0d + stableRate * 700.0d
                - readyPenalty - firstFramePenalty - codecPenalty
                - failurePenalty - bufferPenalty;
    }

    private static double rate(int count, int attempts) {
        return Math.min(1.0d, Math.max(0, count) / (double) attempts);
    }
}
