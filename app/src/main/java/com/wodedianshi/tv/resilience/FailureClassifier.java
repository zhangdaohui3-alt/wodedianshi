package com.wodedianshi.tv.resilience;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CancellationException;

/** Converts low-level failures into recovery decisions without depending on Android. */
public final class FailureClassifier {
    public enum Kind {
        NETWORK, TIMEOUT, RATE_LIMITED, TRANSIENT, PERMANENT, CANCELLED, UNKNOWN
    }

    private FailureClassifier() {}

    public static Kind classify(Throwable failure) {
        if (failure == null) return Kind.UNKNOWN;
        Throwable current = failure;
        boolean interrupted = Thread.currentThread().isInterrupted();
        while (current != null) {
            if (current instanceof CancellationException || current instanceof InterruptedException) {
                return Kind.CANCELLED;
            }
            if (current instanceof SocketTimeoutException) return Kind.TIMEOUT;
            if (current instanceof IOException) return Kind.NETWORK;
            if (current instanceof IllegalArgumentException || current instanceof SecurityException) {
                return Kind.PERMANENT;
            }
            String name = current.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase(java.util.Locale.ROOT);
            if (name.contains("http") && (message.contains("429") || message.contains("rate limit"))) {
                return Kind.RATE_LIMITED;
            }
            current = current.getCause();
        }
        return interrupted ? Kind.CANCELLED : Kind.UNKNOWN;
    }

    public static boolean isRetryable(Kind kind) {
        return kind == Kind.NETWORK || kind == Kind.TIMEOUT
                || kind == Kind.RATE_LIMITED || kind == Kind.TRANSIENT
                || kind == Kind.UNKNOWN;
    }
}
