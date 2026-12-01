package com.wodedianshi.tv.resilience;

import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.Set;

/**
 * Coordinates bounded, verified recovery independently per module.
 *
 * It deliberately does not know how to restart a player, refresh an EPG feed,
 * or rebuild UI. Modules supply those operations and a success verifier.
 */
public final class RecoveryCoordinator {
    public interface Operation<T> { T run() throws Exception; }
    public interface Verifier<T> { boolean isRecovered(T value) throws Exception; }
    public interface Sleeper { void sleep(long millis) throws InterruptedException; }

    public enum Status { RECOVERED, FAILED, NOT_VERIFIED, CIRCUIT_OPEN, BUSY, CANCELLED }

    public static final class Result<T> {
        public final Status status;
        public final int attempts;
        public final T value;
        public final FailureClassifier.Kind failureKind;

        private Result(Status status, int attempts, T value, FailureClassifier.Kind kind) {
            this.status = status;
            this.attempts = attempts;
            this.value = value;
            this.failureKind = kind;
        }

        public boolean recovered() { return status == Status.RECOVERED; }
    }

    private final ConcurrentMap<String, CircuitBreaker> breakers =
            new ConcurrentHashMap<String, CircuitBreaker>();
    private final Set<String> activeModules = ConcurrentHashMap.newKeySet();
    private final Sleeper sleeper;

    public RecoveryCoordinator() { this(Thread::sleep); }

    public RecoveryCoordinator(Sleeper sleeper) {
        if (sleeper == null) throw new IllegalArgumentException("sleeper is required");
        this.sleeper = sleeper;
    }

    public <T> Result<T> recover(String moduleId, RecoveryPolicy policy,
            Operation<T> operation, Verifier<T> verifier) {
        String key = moduleId == null ? "" : moduleId.trim();
        if (key.isEmpty() || policy == null || operation == null || verifier == null) {
            throw new IllegalArgumentException("module, policy, operation and verifier are required");
        }
        if (!activeModules.add(key)) {
            return result(Status.BUSY, 0, null, FailureClassifier.Kind.UNKNOWN);
        }
        try {
            CircuitBreaker breaker = breakers.computeIfAbsent(key, ignored ->
                    new CircuitBreaker(policy.circuitFailureThreshold, policy.circuitOpenMillis));
            FailureClassifier.Kind lastKind = FailureClassifier.Kind.UNKNOWN;
            for (int attempt = 1; attempt <= policy.maxAttempts; attempt++) {
                if (Thread.currentThread().isInterrupted()) {
                    breaker.release();
                    return result(Status.CANCELLED, attempt - 1, null, FailureClassifier.Kind.CANCELLED);
                }
                if (!breaker.tryAcquire()) {
                    return result(Status.CIRCUIT_OPEN, attempt - 1, null, lastKind);
                }
                try {
                    T value = operation.run();
                    if (verifier.isRecovered(value)) {
                        breaker.recordSuccess();
                        return result(Status.RECOVERED, attempt, value, null);
                    }
                    lastKind = FailureClassifier.Kind.TRANSIENT;
                    breaker.recordFailure();
                    if (attempt == policy.maxAttempts) {
                        return result(Status.NOT_VERIFIED, attempt, value, lastKind);
                    }
                } catch (InterruptedException | CancellationException cancelled) {
                    Thread.currentThread().interrupt();
                    breaker.release();
                    return result(Status.CANCELLED, attempt, null, FailureClassifier.Kind.CANCELLED);
                } catch (Exception failure) {
                    lastKind = FailureClassifier.classify(failure);
                    if (!FailureClassifier.isRetryable(lastKind)) {
                        breaker.release();
                        return result(Status.FAILED, attempt, null, lastKind);
                    }
                    breaker.recordFailure();
                    if (attempt == policy.maxAttempts) {
                        return result(Status.FAILED, attempt, null, lastKind);
                    }
                }

                long delay = policy.delayBeforeRetry(attempt - 1);
                if (delay > 0L) {
                    try {
                        sleeper.sleep(delay);
                    } catch (InterruptedException cancelled) {
                        Thread.currentThread().interrupt();
                        breaker.release();
                        return result(Status.CANCELLED, attempt, null, FailureClassifier.Kind.CANCELLED);
                    }
                }
            }
            return result(Status.FAILED, policy.maxAttempts, null, lastKind);
        } finally {
            activeModules.remove(key);
        }
    }

    public CircuitBreaker.State breakerState(String moduleId) {
        CircuitBreaker breaker = breakers.get(moduleId == null ? "" : moduleId.trim());
        return breaker == null ? CircuitBreaker.State.CLOSED : breaker.state();
    }

    private static <T> Result<T> result(Status status, int attempts, T value,
            FailureClassifier.Kind kind) {
        return new Result<T>(status, attempts, value, kind);
    }
}
