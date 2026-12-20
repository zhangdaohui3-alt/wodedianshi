package com.fongmi.quickjs;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Test-only stand-in for the pinned QuickJS API; never packaged in the APK. */
public final class QuickJS {
    public static volatile long lastTimeoutMs;
    public static volatile String lastSource;
    public static volatile boolean neverComplete;
    public static volatile CompletableFuture<Object> lastFuture;
    public static final AtomicInteger closeCount = new AtomicInteger();
    public static final AtomicInteger cancelCount = new AtomicInteger();
    public static volatile String closeThreadName;

    public QuickJS() { }

    public CompletableFuture<Object> evaluateTimed(long timeoutMs, String source, String name) {
        lastTimeoutMs = timeoutMs;
        lastSource = source;
        lastFuture = neverComplete ? new CompletableFuture<>() : CompletableFuture.completedFuture("42");
        return lastFuture;
    }

    public void cancelPending() {
        cancelCount.incrementAndGet();
        CompletableFuture<Object> pending = lastFuture;
        if (pending != null) pending.cancel(true);
    }

    public void close() {
        closeThreadName = Thread.currentThread().getName();
        closeCount.incrementAndGet();
    }

    public static void reset() {
        lastTimeoutMs = 0L;
        lastSource = null;
        neverComplete = false;
        lastFuture = null;
        closeCount.set(0);
        cancelCount.set(0);
        closeThreadName = null;
    }
}
