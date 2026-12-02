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

        /** Register lifecycle cleanup that also runs when cancellation wins before worker start. */
        public void onCancel(Runnable action) { token.onCancel(action); }

        public void cancel() {
            token.cancel();
            future.cancel(true);
        }
    }

    private static final class Token implements Cancellation {
        private boolean cancelled;
        private boolean completed;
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
            completed = true;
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
                if (!cancelled && !completed) engineCancellations.add(action);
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
     * Makes a user-selected session authoritative. Detach under the adapter lock,
     * but dispatch engine cancellation only after releasing it: engine hooks may
     * enqueue UI/JNI work or acquire other lifecycle locks.
     */
    public void activateSession(PlaybackHealthGate.SessionKey session) {
        Request<?> previous;
        synchronized (this) {
            if (closed) throw new IllegalStateException("adapter is closed");
            if (session == null) throw new IllegalArgumentException("session is required");
            if (session.equals(currentSession)) return;
            currentSession = session;
            previous = detachActiveLocked();
        }
        cancelRequest(previous);
    }

    public <T> Request<T> requestRecovery(
            PlaybackHealthGate.SessionKey session, String moduleId, Class<T> resultType,
            RecoveryPolicy policy, RecoveryTask<T> task, SessionVerifier<T> verifier) {
        Request<?> superseded = null;
        Request<T> request;
        FutureTask<RecoveryCoordinator.Result<T>> workerTask;
        synchronized (this) {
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
                superseded = detachActiveLocked();
            }

            final Token token = new Token(this, session);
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
                    token.complete();
                    synchronized (PlayerRecoveryAdapter.this) {
                        if (active != null && active.token == token) active = null;
                    }
                }
            });
            workerTask = future;
            request = new Request<T>(session, moduleId.trim(), resultType, workerTask, token);
            active = request;
        }

        cancelRequest(superseded);
        try {
            executor.execute(workerTask);
        } catch (RuntimeException rejected) {
            synchronized (this) {
                if (active == request) active = null;
            }
            request.cancel();
            throw rejected;
        }
        return request;
    }

    public void cancelCurrentRecovery() {
        Request<?> previous;
        synchronized (this) {
            previous = detachActiveLocked();
        }
        cancelRequest(previous);
    }

    private Request<?> detachActiveLocked() {
        Request<?> previous = active;
        active = null;
        return previous;
    }

    private static void cancelRequest(Request<?> request) {
        if (request != null) request.cancel();
    }

    @Override public void close() {
        Request<?> previous;
        synchronized (this) {
            if (closed) return;
            closed = true;
            previous = detachActiveLocked();
        }
        cancelRequest(previous);
        if (ownsExecutor) executor.shutdownNow();
    }
}
