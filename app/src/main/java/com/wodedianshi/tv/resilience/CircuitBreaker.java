package com.wodedianshi.tv.resilience;

import java.util.function.LongSupplier;

/**
 * Small thread-safe circuit breaker. HALF_OPEN admits exactly one probe so a
 * recovering service cannot be flooded by concurrent retries.
 */
public final class CircuitBreaker {
    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final int failureThreshold;
    private final long openDurationMillis;
    private final LongSupplier clock;
    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long openedAtMillis;
    private boolean probeInFlight;

    public CircuitBreaker(int failureThreshold, long openDurationMillis) {
        this(failureThreshold, openDurationMillis, System::currentTimeMillis);
    }

    public CircuitBreaker(int failureThreshold, long openDurationMillis, LongSupplier clock) {
        if (failureThreshold < 1 || openDurationMillis < 1L || clock == null) {
            throw new IllegalArgumentException("invalid circuit breaker configuration");
        }
        this.failureThreshold = failureThreshold;
        this.openDurationMillis = openDurationMillis;
        this.clock = clock;
    }

    public synchronized boolean tryAcquire() {
        long now = clock.getAsLong();
        if (state == State.OPEN) {
            if (now < openedAtMillis || now - openedAtMillis < openDurationMillis) return false;
            state = State.HALF_OPEN;
            probeInFlight = false;
        }
        if (state == State.HALF_OPEN) {
            if (probeInFlight) return false;
            probeInFlight = true;
        }
        return true;
    }

    public synchronized void recordSuccess() {
        state = State.CLOSED;
        consecutiveFailures = 0;
        openedAtMillis = 0L;
        probeInFlight = false;
    }

    public synchronized void recordFailure() {
        consecutiveFailures++;
        if (state == State.HALF_OPEN || consecutiveFailures >= failureThreshold) {
            state = State.OPEN;
            openedAtMillis = clock.getAsLong();
            probeInFlight = false;
        } else {
            probeInFlight = false;
        }
    }

    /** Release a half-open probe after cancellation or a non-retryable error. */
    public synchronized void release() {
        probeInFlight = false;
    }

    public synchronized State state() { return state; }
    public synchronized int consecutiveFailures() { return consecutiveFailures; }
}
