package com.wodedianshi.tv.resilience;

import static org.junit.Assert.*;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class RecoveryCoreTest {
    private static final class Http429Exception extends IOException {
        Http429Exception() { super("HTTP 429 rate limit"); }
    }

    private static RecoveryPolicy policy(int attempts, int threshold) {
        return new RecoveryPolicy(attempts, 0L, 0L, 2.0d, threshold, 1_000L);
    }

    @Test public void classifiesNetworkPermanentRateLimitAndCancellationFailures() {
        assertEquals(FailureClassifier.Kind.TIMEOUT,
                FailureClassifier.classify(new SocketTimeoutException("late")));
        assertEquals(FailureClassifier.Kind.NETWORK,
                FailureClassifier.classify(new IOException("offline")));
        assertEquals(FailureClassifier.Kind.CANCELLED,
                FailureClassifier.classify(new InterruptedIOException("cancelled")));
        assertEquals(FailureClassifier.Kind.RATE_LIMITED,
                FailureClassifier.classify(new Http429Exception()));
        assertEquals(FailureClassifier.Kind.PERMANENT,
                FailureClassifier.classify(new IllegalArgumentException("bad config")));
        assertEquals(FailureClassifier.Kind.PERMANENT,
                FailureClassifier.classify(new org.xml.sax.SAXException("malformed feed")));
        assertEquals(FailureClassifier.Kind.UNKNOWN,
                FailureClassifier.classify(new NullPointerException("bug")));
        assertFalse(FailureClassifier.isRetryable(FailureClassifier.Kind.PERMANENT));
        assertFalse(FailureClassifier.isRetryable(FailureClassifier.Kind.CANCELLED));
        assertFalse(FailureClassifier.isRetryable(FailureClassifier.Kind.UNKNOWN));
    }

    @Test public void circuitBreakerOpensAndAllowsOnlyOneHalfOpenProbe() {
        AtomicLong now = new AtomicLong(100L);
        CircuitBreaker breaker = new CircuitBreaker(2, 500L, now::get);
        assertTrue(breaker.tryAcquire());
        breaker.recordFailure();
        assertTrue(breaker.tryAcquire());
        breaker.recordFailure();
        assertEquals(CircuitBreaker.State.OPEN, breaker.state());
        assertFalse(breaker.tryAcquire());
        now.addAndGet(500L);
        assertTrue(breaker.tryAcquire());
        assertEquals(CircuitBreaker.State.HALF_OPEN, breaker.state());
        assertFalse(breaker.tryAcquire());
        breaker.release();
        assertTrue(breaker.tryAcquire());
        breaker.recordSuccess();
        assertEquals(CircuitBreaker.State.CLOSED, breaker.state());
        assertEquals(0, breaker.consecutiveFailures());
    }

    @Test public void coordinatorRetriesTransientFailureAndRequiresVerifiedSuccess() {
        RecoveryCoordinator coordinator = new RecoveryCoordinator(millis -> {});
        AtomicInteger calls = new AtomicInteger();
        RecoveryCoordinator.Result<String> result = coordinator.recover(
                "epg-source:one", policy(3, 3),
                () -> {
                    if (calls.incrementAndGet() == 1) throw new IOException("temporary");
                    return "loaded";
                },
                value -> "loaded".equals(value));
        assertEquals(RecoveryCoordinator.Status.RECOVERED, result.status);
        assertEquals(2, result.attempts);
        assertEquals("loaded", result.value);
        assertEquals(CircuitBreaker.State.CLOSED, coordinator.breakerState("epg-source:one"));
    }

    @Test public void coordinatorDoesNotRetryPermanentOrUnknownFailure() {
        RecoveryCoordinator coordinator = new RecoveryCoordinator(millis -> {});
        AtomicInteger calls = new AtomicInteger();
        RecoveryCoordinator.Result<String> permanent = coordinator.recover(
                "channel-catalogue", policy(5, 2),
                () -> { calls.incrementAndGet(); throw new IllegalArgumentException("invalid mapping"); },
                value -> true);
        assertEquals(RecoveryCoordinator.Status.FAILED, permanent.status);
        assertEquals(FailureClassifier.Kind.PERMANENT, permanent.failureKind);
        assertEquals(1, calls.get());

        RecoveryCoordinator.Result<String> unknown = coordinator.recover(
                "ui-renderer", policy(5, 2),
                () -> { calls.incrementAndGet(); throw new NullPointerException("programming defect"); },
                value -> true);
        assertEquals(RecoveryCoordinator.Status.FAILED, unknown.status);
        assertEquals(FailureClassifier.Kind.UNKNOWN, unknown.failureKind);
        assertEquals(2, calls.get());
        assertEquals(CircuitBreaker.State.CLOSED, coordinator.breakerState("channel-catalogue"));
    }

    @Test public void coordinatorStopsWhenRecoveryCannotBeVerified() {
        RecoveryCoordinator coordinator = new RecoveryCoordinator(millis -> {});
        RecoveryCoordinator.Result<Boolean> result = coordinator.recover(
                "player", policy(4, 1), () -> Boolean.FALSE, value -> value);
        assertEquals(RecoveryCoordinator.Status.CIRCUIT_OPEN, result.status);
        assertEquals(1, result.attempts);
        assertEquals(CircuitBreaker.State.OPEN, coordinator.breakerState("player"));
    }

    @Test public void concurrentRecoveryForSameModuleIsDeduplicated() throws Exception {
        RecoveryCoordinator coordinator = new RecoveryCoordinator(millis -> {});
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread worker = new Thread(() -> coordinator.recover(
                "player", policy(1, 2),
                () -> { entered.countDown(); release.await(); return "ready"; },
                "ready"::equals));
        worker.start();
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        RecoveryCoordinator.Result<String> second = coordinator.recover(
                "player", policy(1, 2), () -> "unexpected", value -> true);
        assertEquals(RecoveryCoordinator.Status.BUSY, second.status);
        release.countDown();
        worker.join(2_000L);
        assertFalse(worker.isAlive());
    }

    @Test public void backoffIsBounded() {
        RecoveryPolicy policy = new RecoveryPolicy(5, 100L, 250L, 2.0d, 3, 1_000L);
        assertEquals(100L, policy.delayBeforeRetry(0));
        assertEquals(200L, policy.delayBeforeRetry(1));
        assertEquals(250L, policy.delayBeforeRetry(2));
        assertEquals(250L, policy.delayBeforeRetry(20));
    }
}
