package com.wodedianshi.tv.resilience;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

/**
 * Bridges asynchronous player sessions to the synchronous, bounded recovery core.
 * The adapter owns cancellation and execution context; engine implementations own
 * the actual stop/release operation and register non-blocking cancellation dispatchers.
 */
public final class PlayerRecoveryAdapter implements AutoCloseable {
    public interface RecoveryTask<T> {
        T run(Cancellation cancellation) throws Exception;
    }

    public interface Cancellation {
        boolean isCancelled();
        void throwIfCancelled() throws InterruptedException;
        /** Register a fast, non-blocking dispatcher for engine cancellation. */
        void onCancel(Runnable engineCancellation);
        /** Current playback generation owned by this recovery operation. */
        PlaybackHealthGate.SessionKey playbackSession();
        /** Atomically transfer ownership to a generation started by this operation. */
        boolean transitionPlaybackSession(PlaybackHealthGate.SessionKey nextSession);
    }

    public interface SessionVerifier<T> {
        boolean isRecovered(T value, PlaybackHealthGate.SessionKey playbackSession) throws Exception;
    }

    public static final class Request<T> {
        public final PlaybackHealthGate.SessionKey session;
        public final String moduleId;
        public final Class<T> resultType;
        public final Future<RecoveryCoordinator.Result<T>> future;
        private final Token token;

        private Request(PlaybackHealthGate.SessionKey session, String moduleId, Class<T> resultType,
                Future<RecoveryCoordinator.Result<T>> future, Token token) {
            this.session = session;
            this.moduleId = moduleId;
            this.resultType = resultType;
            this.future = future;
            this.token = token;
        }

        /** Immutable origin session; playbackSession() follows recovery-owned generation transitions. */
        public PlaybackHealthGate.SessionKey playbackSession() { return token.playbackSession(); }

        public void cancel() {
            token.cancel();
            future.cancel(true);
        }
    }

    private static final class Token implements Cancellation {
        private boolean cancelled;
        private boolean transitionOpen = true;
        private volatile PlaybackHealthGate.SessionKey playbackSession;
        private final PlayerRecoveryAdapter owner;
        private final List<Runnable> engineCancellations = new ArrayList<Runnable>();

        Token(PlayerRecoveryAdapter owner, PlaybackHealthGate.SessionKey session) {
            this.owner = owner;
            this.playbackSession = session;
        }

        @Override public synchronized boolean isCancelled() { return cancelled; }

        @Override public PlaybackHealthGate.SessionKey playbackSession() { return playbackSession; }

        @Override public boolean transitionPlaybackSession(PlaybackHealthGate.SessionKey nextSession) {
            return owner.transitionPlaybackSession(this, nextSession);
        }

        synchronized boolean transitionTo(PlaybackHealthGate.SessionKey expected,
                PlaybackHealthGate.SessionKey next) {
            if (cancelled || !transitionOpen || expected == null || !expected.equals(playbackSession)) {
                return false;
            }
            playbackSession = next;
            return true;
        }

        synchronized void finishTransitions() { transitionOpen = false; }

        /** Disarm in-flight cancellation hooks after the operation has completed normally. */
        synchronized void complete() {
            transitionOpen = false;
            engineCancellations.clear();
        }

        @Override public void throwIfCancelled() throws InterruptedException {
            if (isCancelled() || Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("player recovery cancelled");
            }
        }

        @Override public void onCancel(Runnable action) {
            if (action == null) return;
            boolean runNow;
            synchronized (this) {
                runNow = cancelled;
                if (!cancelled) engineCancellations.add(action);
            }
            if (runNow) runSafely(action);
        }

        void cancel() {
            List<Runnable> actions;
            synchronized (this) {
                if (cancelled) return;
                cancelled = true;
                actions = new ArrayList<Runnable>(engineCancellations);
                engineCancellations.clear();
                notifyAll();
            }
            for (Runnable action : actions) runSafely(action);
        }

        private static void runSafely(Runnable action) {
            try { action.run(); } catch (RuntimeException ignored) {
                // One broken engine hook must not prevent other cancellation hooks.
            }
        }
    }

    private synchronized boolean transitionPlaybackSession(Token token,
            PlaybackHealthGate.SessionKey nextSession) {
        if (closed || nextSession == null || active == null || active.token != token
                || active.future.isDone() || token.isCancelled()) return false;
        PlaybackHealthGate.SessionKey ownedSession = token.playbackSession();
        if (ownedSession == null || !ownedSession.equals(currentSession)
                || !token.transitionTo(ownedSession, nextSession)) return false;
        currentSession = nextSession;
        return true;
    }

    private final RecoveryCoordinator coordinator;
    private final ExecutorService executor;
    private final boolean ownsExecutor;
    private Request<?> active;
    private PlaybackHealthGate.SessionKey currentSession;
    private boolean closed;

    /** Creates a dedicated single-thread recovery executor; never runs on the UI/player thread. */
    public PlayerRecoveryAdapter(RecoveryCoordinator coordinator) {
        this(coordinator, Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "player-recovery");
            thread.setDaemon(true);
            return thread;
        }), true);
    }

    /** Allows deterministic executor injection in tests and host-managed lifecycle. */
    public PlayerRecoveryAdapter(RecoveryCoordinator coordinator, ExecutorService executor) {
        this(coordinator, executor, false);
    }

    private PlayerRecoveryAdapter(RecoveryCoordinator coordinator, ExecutorService executor,
            boolean ownsExecutor) {
        if (coordinator == null || executor == null) {
            throw new IllegalArgumentException("coordinator and executor are required");
        }
        this.coordinator = coordinator;
        this.executor = executor;
        this.ownsExecutor = ownsExecutor;
    }

    /**
     * Makes a user-selected session authoritative. Switching session invalidates
     * the old task and dispatches all registered engine cancellations immediately.
     */
    public synchronized void activateSession(PlaybackHealthGate.SessionKey session) {
        if (closed) throw new IllegalStateException("adapter is closed");
        if (session == null) throw new IllegalArgumentException("session is required");
        if (session.equals(currentSession)) return;
        currentSession = session;
        cancelActiveLocked();
    }

    public synchronized <T> Request<T> requestRecovery(
            PlaybackHealthGate.SessionKey session, String moduleId, Class<T> resultType,
            RecoveryPolicy policy, RecoveryTask<T> task, SessionVerifier<T> verifier) {
        if (closed) throw new IllegalStateException("adapter is closed");
        if (session == null || moduleId == null || moduleId.trim().isEmpty()
                || resultType == null || policy == null || task == null || verifier == null) {
            throw new IllegalArgumentException("session, module, result type, policy, task and verifier are required");
        }
        if (!session.equals(currentSession)) {
            throw new IllegalStateException("recovery requested for an inactive playback session");
        }
        if (active != null && !active.future.isDone()) {
            if (active.token.playbackSession().equals(session)
                    && active.moduleId.equals(moduleId.trim())
                    && active.resultType.equals(resultType)) {
                @SuppressWarnings("unchecked")
                Request<T> existing = (Request<T>) active;
                return existing;
            }
            // A different module or result contract must supersede this single-flight request.
            cancelActiveLocked();
        }

        final Token token = new Token(this, session);
        // The generic coordinator may retry verification. Player startup is a
        // side effect, so execute it exactly once and let later attempts re-check
        // health for the same replacement generation instead of starting engines again.
        final java.util.concurrent.atomic.AtomicBoolean operationExecuted =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicReference<T> operationValue =
                new java.util.concurrent.atomic.AtomicReference<T>();
        final java.util.concurrent.atomic.AtomicReference<Exception> operationFailure =
                new java.util.concurrent.atomic.AtomicReference<Exception>();
        FutureTask<RecoveryCoordinator.Result<T>> future = new FutureTask<>(() -> {
            try {
                return coordinator.recover(moduleId, policy, () -> {
                    token.throwIfCancelled();
                    if (operationExecuted.compareAndSet(false, true)) {
                        try {
                            T value = task.run(token);
                            // Freeze the generation before verification so a late task callback
                            // cannot move the verifier onto a different playback session.
                            token.finishTransitions();
                            if (value != null && !resultType.isInstance(value)) {
                                throw new ClassCastException("recovery result does not match " + resultType.getName());
                            }
                            operationValue.set(value);
                        } catch (Exception failure) {
                            token.finishTransitions();
                            operationFailure.set(failure);
                            throw failure;
                        }
                    }
                    token.throwIfCancelled();
                    Exception failure = operationFailure.get();
                    if (failure != null) throw failure;
                    return operationValue.get();
                }, value -> {
                    token.throwIfCancelled();
                    return verifier.isRecovered(value, token.playbackSession());
                });
            } finally {
                // Completed requests must not retain cancellation hooks that could
                // tear down a healthy engine during a later, unrelated user tune.
                token.complete();
                synchronized (PlayerRecoveryAdapter.this) {
                    if (active != null && active.token == token) active = null;
                }
            }
        });
        Request<T> request = new Request<T>(session, moduleId.trim(), resultType, future, token);
        // Publish ownership before the worker can run: a fast task may transition
        // playback generations immediately after it starts.
        active = request;
        try {
            executor.execute(future);
        } catch (RuntimeException rejected) {
            if (active == request) active = null;
            request.cancel();
            throw rejected;
        }
        return request;
    }

    public synchronized void cancelCurrentRecovery() {
        cancelActiveLocked();
    }

    private void cancelActiveLocked() {
        if (active != null) active.cancel();
        active = null;
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        cancelActiveLocked();
        if (ownsExecutor) executor.shutdownNow();
    }
}
