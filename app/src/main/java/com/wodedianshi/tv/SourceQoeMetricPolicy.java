package com.wodedianshi.tv;

/** Overflow-safe updates for persisted source QoE counters and running latency averages. */
public final class SourceQoeMetricPolicy {
    private SourceQoeMetricPolicy() {}

    /** Increments a persisted event count without wrapping a corrupted or saturated value. */
    public static int increment(int count) {
        if (count < 0) return 1;
        return count == Integer.MAX_VALUE ? Integer.MAX_VALUE : count + 1;
    }

    /**
     * Updates an average using the number of samples already included.
     * Inputs are clamped to non-negative values; the delta formulation avoids
     * multiplying a large average by its sample count.
     */
    public static long updatedAverage(long average, int sampleCount, long sample) {
        long safeAverage = Math.max(0L, average);
        long safeSample = Math.max(0L, sample);
        long divisor = (long) Math.max(0, sampleCount) + 1L;
        return safeAverage + (safeSample - safeAverage) / divisor;
    }
}
