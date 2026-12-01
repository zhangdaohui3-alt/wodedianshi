package com.wodedianshi.tv.resilience;

import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Bridges asynchronous player sessions to the synchronous, bounded recovery core.
 * The adapter owns cancellation and execution context; engine implementations own
 * the actual stop/release operation and register it with the cancellation token.
 */
public final class PlayerRecoveryAdapter implements AutoCloseable {
    public interface RecoveryTask<T> {
        T run(Cancellation cancellation) throws Exception;
    }

    public interface Cancellation {
        boolean isCancelled();
        void throwIfCancelled() throws InterruptedException;
        void onCancel(Runnable engineCancellation);
    }

    public static final class Request<T> {
        public final PlaybackHealthGate.SessionKey session;
        public final Future<RecoveryCoordinator.Result<T>> future;
        private final Token token;

        private Request(PlaybackHealthGate.SessionKey session,
                Future<RecoveryCoordinator.Result<T>> future, Token token) {
            this.session = session;
            this.future = future;
            this.token = token;
        }

        public void cancel() {
            token.cancel();
            future.cancel(true);
        }
    }

    private static final class Token implements Cancellation {
        private boolean cancelled;
        private Runnable engineCancellation;

        @Override public synchronized boolean isCancelled() { return cancelled; }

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
                if (!cancelled) engineCancellation = action;
            }
            if (runNow) runSafely(action);
        }

        void cancel() {
            Runnable action;
            synchronized (this) {
                if (cancelled) return;
                cancelled = true;
                action = engineCancellation;
                engineCancellation = null;
                notifyAll();
            }
            if (action != null) runSafely(action);
        }

        private static void runSafely(Runnable action) {
            try { action.run(); } catch (RuntimeException ignored) {
                // Cancellation must continue even if an engine's stop hook fails.
            }
        }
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
     * the old task and invokes its registered engine cancellation hook immediately.
     */
    public synchronized void activateSession(PlaybackHealthGate.SessionKey session) {
        if (closed) throw new IllegalStateException("adapter is closed");
        if (session == null) throw new IllegalArgumentException("session is required");
        if (session.equals(currentSession)) return;
        currentSession = session;
        cancelActiveLocked();
    }

    public synchronized <T> Request<T> requestRecovery(
            PlaybackHealthGate.SessionKey session, String moduleId, RecoveryPolicy policy,
            RecoveryTask<T> task, RecoveryCoordinator.Verifier<T> verifier) {
        if (closed) throw new IllegalStateException("adapter is closed");
        if (session == null || moduleId == null || policy == null || task == null || verifier == null) {
            throw new IllegalArgumentException("session, module, policy, task and verifier are required");
        }
        if (!session.equals(currentSession)) {
            throw new IllegalStateException("recovery requested for an inactive playback session");
        }
        if (active != null && !active.future.isDone() && active.session.equals(session)) {
            @SuppressWarnings("unchecked")
            Request<T> existing = (Request<T>) active;
            return existing;
        }

        final Token token = new Token();
        Future<RecoveryCoordinator.Result<T>> future = executor.submit(() ->
                coordinator.recover(moduleId, policy, () -> {
                    token.throwIfCancelled();
                    T value = task.run(token);
                    token.throwIfCancelled();
                    return value;
                }, value -> {
                    token.throwIfCancelled();
                    return verifier.isRecovered(value);
                }));
        Request<T> request = new Request<T>(session, future, token);
        active = request;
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
