package com.wodedianshi.tv.resilience;

/** Bounded retry and circuit-breaker settings for one independently recoverable module. */
public final class RecoveryPolicy {
    public final int maxAttempts;
    public final long initialBackoffMillis;
    public final long maxBackoffMillis;
    public final double backoffMultiplier;
    public final int circuitFailureThreshold;
    public final long circuitOpenMillis;

    public RecoveryPolicy(int maxAttempts, long initialBackoffMillis, long maxBackoffMillis,
            double backoffMultiplier, int circuitFailureThreshold, long circuitOpenMillis) {
        if (maxAttempts < 1 || initialBackoffMillis < 0L || maxBackoffMillis < initialBackoffMillis
                || backoffMultiplier < 1.0d || circuitFailureThreshold < 1 || circuitOpenMillis < 1L) {
            throw new IllegalArgumentException("invalid recovery policy");
        }
        this.maxAttempts = maxAttempts;
        this.initialBackoffMillis = initialBackoffMillis;
        this.maxBackoffMillis = maxBackoffMillis;
        this.backoffMultiplier = backoffMultiplier;
        this.circuitFailureThreshold = circuitFailureThreshold;
        this.circuitOpenMillis = circuitOpenMillis;
    }

    /** Zero-based retry index: index 0 is the wait before attempt two. */
    public long delayBeforeRetry(int retryIndex) {
        if (retryIndex < 0 || initialBackoffMillis == 0L) return 0L;
        double delay = initialBackoffMillis;
        for (int i = 0; i < retryIndex && delay < maxBackoffMillis; i++) {
            delay *= backoffMultiplier;
        }
        if (Double.isInfinite(delay) || delay >= maxBackoffMillis) return maxBackoffMillis;
        return Math.min(maxBackoffMillis, (long) delay);
    }
}
