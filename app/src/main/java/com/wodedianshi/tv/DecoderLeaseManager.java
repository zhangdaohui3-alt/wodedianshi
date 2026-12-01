package com.wodedianshi.tv;

/**
 * Process-local, instance-level decoder lease state machine.
 *
 * A lease token represents one concrete player lifetime, not an Activity.
 * Callers must create a fresh token for each Media3/LibVLC player instance.
 * This class intentionally owns no Android objects and retains no Activity.
 *
 * This is an isolated foundation: production call sites must not be migrated
 * until every acquire/release path has been mapped to the same process-wide
 * manager and its release confirmations have been audited.
 */
final class DecoderLeaseManager {
    enum State { IDLE, OWNED, RELEASING, QUARANTINED }

    private State state = State.IDLE;
    private Object ownerLease;

    /** A duplicate claim, even by the same token, is rejected. */
    synchronized boolean tryAcquire(Object lease) {
        if (lease == null || state != State.IDLE) return false;
        ownerLease = lease;
        state = State.OWNED;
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
