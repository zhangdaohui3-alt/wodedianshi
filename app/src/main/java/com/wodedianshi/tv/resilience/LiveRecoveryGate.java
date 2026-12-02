package com.wodedianshi.tv.resilience;

/**
 * Session-scoped single-flight gate for live playback recovery.
 *
 * Watchdog signals (clock stall, renderer stall, missing frame) can arrive in
 * the same interval. Only the first signal for the active tune may start a
 * recovery; a new tune opens a fresh gate and stale sessions are rejected.
 */
public final class LiveRecoveryGate {
    private String activeMediaId = "";
    private boolean recoveryStarted;

    /** Opens a new recovery window for the newly assigned playback generation. */
    public synchronized void beginSession(String mediaId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            throw new IllegalArgumentException("mediaId is required");
        }
        activeMediaId = mediaId;
        recoveryStarted = false;
    }

    /** Invalidates all pending watchdog decisions when playback is stopped or left. */
    public synchronized void invalidate() {
        activeMediaId = "";
        recoveryStarted = false;
    }

    /**
     * Atomically claims recovery for the active media session.
     * Duplicate watchdog triggers and callbacks from older sessions are ignored.
     */
    public synchronized boolean tryBeginRecovery(String mediaId) {
        if (mediaId == null || mediaId.isEmpty() || !activeMediaId.equals(mediaId)
                || recoveryStarted) {
            return false;
        }
        recoveryStarted = true;
        return true;
    }

    public synchronized boolean isRecoveryStartedFor(String mediaId) {
        return recoveryStarted && activeMediaId.equals(mediaId);
    }

    public synchronized boolean isCurrent(String mediaId) {
        return mediaId != null && !mediaId.isEmpty() && activeMediaId.equals(mediaId);
    }
}
