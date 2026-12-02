package com.wodedianshi.tv.resilience;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CancellationException;

/** Converts low-level failures into conservative recovery decisions without Android dependencies. */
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
            // SocketTimeoutException extends InterruptedIOException, so classify it first.
            if (current instanceof SocketTimeoutException) return Kind.TIMEOUT;
            if (current instanceof InterruptedIOException) return Kind.CANCELLED;
            String name = current.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase(java.util.Locale.ROOT);
            // Check HTTP status before IOException: most HTTP response exceptions extend IOException.
            if (name.contains("http") && (message.contains("429") || message.contains("rate limit"))) {
                return Kind.RATE_LIMITED;
            }
            if (current instanceof IOException) return Kind.NETWORK;
            if (current instanceof IllegalArgumentException || current instanceof SecurityException
                    || current instanceof org.xml.sax.SAXException) {
                return Kind.PERMANENT;
            }
            current = current.getCause();
        }
        return interrupted ? Kind.CANCELLED : Kind.UNKNOWN;
    }

    /** Unknown failures are not retried: programming/configuration defects must not loop. */
    public static boolean isRetryable(Kind kind) {
        return kind == Kind.NETWORK || kind == Kind.TIMEOUT
                || kind == Kind.RATE_LIMITED || kind == Kind.TRANSIENT;
    }
}
