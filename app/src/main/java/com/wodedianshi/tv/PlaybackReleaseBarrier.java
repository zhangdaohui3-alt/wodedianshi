package com.wodedianshi.tv;

/**
 * One-shot, fail-closed barrier for handing the shared decoder from one
 * playback target to another.
 *
 * Register every engine teardown before starting asynchronous release work.
 * A successful continuation is delivered only after registration is sealed
 * and every registered engine confirms release. Any failed release closes the
 * barrier immediately; it can never later become successful.
 *
 * This class deliberately knows nothing about Android, player implementations,
 * Activity state, or playback targets. Callers must still validate their
 * captured session authority immediately before starting the next target.
 */
public final class PlaybackReleaseBarrier {
    public enum State { COLLECTING, WAITING, RELEASED, FAILED }

    /** A single engine's exactly-once release result. */
    public static final class Ticket {
        private final PlaybackReleaseBarrier owner;
        private boolean completed;

        private Ticket(PlaybackReleaseBarrier owner) {
            this.owner = owner;
        }

        /** Confirm that this engine has fully released its decoder resources. */
        public void confirmReleased() {
            owner.complete(this, true);
        }

        /** Report an unconfirmed/failed release. The barrier fails closed. */
        public void fail() {
            owner.complete(this, false);
        }
    }

    private State state = State.COLLECTING;
    private int pending;
    private boolean sealed;
    private boolean callbacksRegistered;
    private Runnable onReleased;
    private Runnable onFailure;

    /** Register one engine before its asynchronous release is started. */
    public synchronized Ticket registerEngine() {
        if (sealed || state == State.RELEASED || state == State.FAILED) {
            throw new IllegalStateException("Release barrier is already sealed");
        }
        pending++;
        return new Ticket(this);
    }

    /**
     * Install continuations. They are invoked at most once and outside the
     * barrier monitor, including when registered after a terminal result.
     */
    public void whenComplete(Runnable released, Runnable failure) {
        Runnable callback;
        synchronized (this) {
            if (callbacksRegistered) {
                throw new IllegalStateException("Release callbacks already registered");
            }
            callbacksRegistered = true;
            onReleased = released;
            onFailure = failure;
            callback = terminalCallbackLocked();
        }
        run(callback);
    }

    /** No more engines may be registered; zero engines is a valid empty barrier. */
    public void seal() {
        Runnable callback;
        synchronized (this) {
            if (sealed) return;
            sealed = true;
            if (state == State.COLLECTING) state = State.WAITING;
            finishIfReadyLocked();
            callback = terminalCallbackLocked();
        }
        run(callback);
    }

    public synchronized State state() {
        return state;
    }

    public synchronized int pendingEngineCount() {
        return pending;
    }

    private void complete(Ticket ticket, boolean released) {
        Runnable callback;
        synchronized (this) {
            if (ticket.owner != this || ticket.completed) return;
            ticket.completed = true;
            if (state == State.RELEASED) return;
            // Even after one engine fails the barrier, account for other
            // outstanding teardowns as their callbacks eventually arrive.
            if (pending > 0) pending--;
            if (state == State.FAILED) return;
            if (!released) {
                state = State.FAILED;
            } else {
                finishIfReadyLocked();
            }
            callback = terminalCallbackLocked();
        }
        run(callback);
    }

    private void finishIfReadyLocked() {
        if (sealed && pending == 0 && state != State.FAILED) {
            state = State.RELEASED;
        }
    }

    private Runnable terminalCallbackLocked() {
        if (!callbacksRegistered) return null;
        if (state == State.RELEASED) return takeReleasedCallbackLocked();
        if (state == State.FAILED) return takeFailureCallbackLocked();
        return null;
    }

    // The chosen callback is cleared so it cannot be dispatched twice.
    private Runnable takeReleasedCallbackLocked() {
        Runnable callback = onReleased;
        onReleased = null;
        onFailure = null;
        return callback;
    }

    private Runnable takeFailureCallbackLocked() {
        Runnable callback = onFailure;
        onReleased = null;
        onFailure = null;
        return callback;
    }

    private static void run(Runnable callback) {
        if (callback != null) callback.run();
    }
}
