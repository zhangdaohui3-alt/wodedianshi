package com.wodedianshi.tv;

/**
 * Ensures a VOD route attempt contributes at most one terminal output failure.
 * Media3 and LibVLC are engines for the same route, not separate source attempts.
 */
public final class VodPlaybackFailureLedger {
    private long activeAttempt = Long.MIN_VALUE;
    private boolean failureRecorded;

    public synchronized void begin(long attemptId) {
        activeAttempt = attemptId;
        failureRecorded = false;
    }

    /** Claims the one terminal failure slot; stale sessions and duplicate engine callbacks lose. */
    public synchronized boolean claimTerminalFailure(long attemptId) {
        if (attemptId != activeAttempt || failureRecorded) return false;
        failureRecorded = true;
        return true;
    }
}
