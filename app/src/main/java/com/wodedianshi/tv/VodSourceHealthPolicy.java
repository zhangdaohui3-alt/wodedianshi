package com.wodedianshi.tv;

/**
 * Deterministic, per-source health and recovery policy for VOD adapters.
 *
 * This policy does not perform network I/O or mutate source configuration. The
 * VOD coordinator owns persistence and decides when to schedule the next probe.
 */
public final class VodSourceHealthPolicy {
    public static final int CIRCUIT_FAILURE_THRESHOLD = 3;
    public static final long[] RETRY_BACKOFF_MS = {
            60_000L, 5 * 60_000L, 15 * 60_000L, 60 * 60_000L
    };

    public enum State { HEALTHY, DEGRADED, CIRCUIT_OPEN }

    public static final class Snapshot {
        public final State state;
        public final int consecutiveFailures;
        public final long lastSuccessAtMs;
        public final long lastFailureAtMs;
        public final long nextAttemptAtMs;

        private Snapshot(State state, int consecutiveFailures, long lastSuccessAtMs,
                         long lastFailureAtMs, long nextAttemptAtMs) {
            this.state = state;
            this.consecutiveFailures = consecutiveFailures;
            this.lastSuccessAtMs = lastSuccessAtMs;
            this.lastFailureAtMs = lastFailureAtMs;
            this.nextAttemptAtMs = nextAttemptAtMs;
        }

        /** Applies the backoff window in both degraded and circuit-open states. */
        public boolean canAttempt(long nowMs) {
            return Math.max(0L, nowMs) >= nextAttemptAtMs;
        }
    }

    private VodSourceHealthPolicy() {}

    public static Snapshot initial() {
        return new Snapshot(State.HEALTHY, 0, 0L, 0L, 0L);
    }

    /** Restores a previously persisted snapshot without trusting invalid counters or timestamps. */
    public static Snapshot restore(State state, int failures, long lastSuccessAtMs,
                                   long lastFailureAtMs, long nextAttemptAtMs) {
        int safeFailures = Math.max(0, failures);
        // The failure streak is authoritative. A stale/corrupt state label must
        // never downgrade a three-failure circuit back to an attemptable state.
        State safeState = safeFailures >= CIRCUIT_FAILURE_THRESHOLD
                ? State.CIRCUIT_OPEN : safeFailures == 0 ? State.HEALTHY : State.DEGRADED;
        long safeNextAttemptAtMs = safeFailures == 0 ? 0L : Math.max(0L, nextAttemptAtMs);
        return new Snapshot(safeState, safeFailures, Math.max(0L, lastSuccessAtMs),
                Math.max(0L, lastFailureAtMs), safeNextAttemptAtMs);
    }

    /** A successful request closes the circuit and clears the failure streak. */
    public static Snapshot recordSuccess(Snapshot previous, long nowMs) {
        if (previous == null) previous = initial();
        return new Snapshot(State.HEALTHY, 0, Math.max(0L, nowMs),
                previous.lastFailureAtMs, 0L);
    }

    /**
     * Record a failed source operation. The first two failures degrade the
     * source; the third opens its circuit. Retry delay grows but is capped.
     */
    public static Snapshot recordFailure(Snapshot previous, long nowMs) {
        if (previous == null) previous = initial();
        int failures = previous.consecutiveFailures == Integer.MAX_VALUE
                ? Integer.MAX_VALUE : previous.consecutiveFailures + 1;
        int backoffIndex = Math.min(failures - 1, RETRY_BACKOFF_MS.length - 1);
        long delay = RETRY_BACKOFF_MS[backoffIndex];
        long safeNow = Math.max(0L, nowMs);
        long nextAttempt = safeNow > Long.MAX_VALUE - delay
                ? Long.MAX_VALUE : safeNow + delay;
        State state = failures >= CIRCUIT_FAILURE_THRESHOLD
                ? State.CIRCUIT_OPEN : State.DEGRADED;
        return new Snapshot(state, failures, previous.lastSuccessAtMs,
                safeNow, nextAttempt);
    }

    /** User/configuration changes may explicitly reset an isolated source. */
    public static Snapshot reset() {
        return initial();
    }
}
