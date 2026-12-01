package com.wodedianshi.tv;

/**
 * Process-wide, instance-level decoder lease state machine.
 *
 * Production code must use process(); the package-private constructor exists
 * only so unit tests can create isolated state machines. A lease token
 * represents one concrete player lifetime, never an Activity or View.
 *
 * This remains an isolated foundation until every production acquire/release
 * path has been migrated and audited.
 */
final class DecoderLeaseManager {
    enum State { IDLE, OWNED, RELEASING, QUARANTINED }

    private static final DecoderLeaseManager PROCESS = new DecoderLeaseManager();

    static DecoderLeaseManager process() {
        return PROCESS;
    }

    // Keep package-private for deterministic, isolated unit tests only.
    DecoderLeaseManager() { }

    private State state = State.IDLE;
    private Object ownerLease;

    /** A duplicate claim, even by the same token, is rejected. */
    synchronized boolean tryAcquire(Object lease) {
        if (lease == null || state != State.IDLE) return false;
        ownerLease = lease;
        state = State.OWNED;
        return true;
    }

    /**
     * Roll back a reservation only when player construction failed before a
     * native/player instance was created. Never use this for an uncertain release.
     */
    synchronized boolean cancelUnstarted(Object lease) {
        if (lease == null || lease != ownerLease || state != State.OWNED) return false;
        ownerLease = null;
        state = State.IDLE;
        return true;
    }

    /** Only the current lease may begin its one release transition. */
    synchronized boolean beginRelease(Object lease) {
        if (lease == null || lease != ownerLease || state != State.OWNED) return false;
        state = State.RELEASING;
        return true;
    }

    /** A normal native/player release confirmation returns the manager to IDLE. */
    synchronized boolean confirmRelease(Object lease) {
        if (lease == null || lease != ownerLease || state != State.RELEASING) return false;
        ownerLease = null;
        state = State.IDLE;
        return true;
    }

    /** Uncertain release permanently blocks new leases for this process lifetime. */
    synchronized boolean failRelease(Object lease) {
        if (lease == null || lease != ownerLease || state != State.RELEASING) return false;
        state = State.QUARANTINED;
        return true;
    }

    synchronized State state() {
        return state;
    }

    synchronized boolean isOwnedBy(Object lease) {
        return lease != null && lease == ownerLease
                && (state == State.OWNED || state == State.RELEASING);
    }
}
