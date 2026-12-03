package com.wodedianshi.tv.resilience;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class PlayerRecoveryAdapterTest {
    private RecoveryPolicy policy() {
        return new RecoveryPolicy(1, 0, 0, 1.0d, 2, 1000);
    }

    @Test public void recoveryRunsOffCallerThread() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        try {
            PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(1, "live-1");
            adapter.activateSession(key);
            String caller = Thread.currentThread().getName();
            AtomicReference<String> worker = new AtomicReference<>();
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    key, "playback", String.class, policy(), cancellation -> {
                        worker.set(Thread.currentThread().getName());
                        return "started";
                    }, (value, playbackSession) -> true);
            assertTrue(request.future.get(2, TimeUnit.SECONDS).recovered());
            assertNotEquals(caller, worker.get());
            assertEquals("player-recovery", worker.get());
        } finally {
            adapter.close();
        }
    }

    @Test public void completedRecoveryDisarmsCancellationHooksBeforeNextUserTune() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        AtomicInteger cancellationCalls = new AtomicInteger();
        try {
            PlaybackHealthGate.SessionKey first = new PlaybackHealthGate.SessionKey(20, "recovered");
            PlaybackHealthGate.SessionKey second = new PlaybackHealthGate.SessionKey(21, "user-tune");
            adapter.activateSession(first);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    first, "playback", String.class, policy(), cancellation -> {
                        cancellation.onCancel(cancellationCalls::incrementAndGet);
                        return "healthy";
                    }, (value, playbackSession) -> "healthy".equals(value));
            assertTrue(request.future.get(2, TimeUnit.SECONDS).recovered());

            // A later tune changes session ownership, but a completed operation
            // must not dispatch stale cancellation hooks against the healthy engine.
            adapter.activateSession(second);
            assertEquals(0, cancellationCalls.get());
            assertFalse(request.future.isCancelled());
        } finally {
            adapter.close();
        }
    }

    @Test public void switchingSessionCancelsWorkerAndUnderlyingEngineAttempt() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch engineCancelled = new CountDownLatch(1);
        try {
            PlaybackHealthGate.SessionKey first = new PlaybackHealthGate.SessionKey(2, "old");
            PlaybackHealthGate.SessionKey second = new PlaybackHealthGate.SessionKey(3, "new");
            adapter.activateSession(first);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    first, "playback", String.class, policy(), cancellation -> {
                        cancellation.onCancel(engineCancelled::countDown);
                        started.countDown();
                        new CountDownLatch(1).await();
                        return "late";
                    }, (value, playbackSession) -> true);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            adapter.activateSession(second);
            assertTrue(engineCancelled.await(2, TimeUnit.SECONDS));
            assertTrue(request.future.isCancelled());
        } finally {
            adapter.close();
        }
    }

    @Test public void cancellationRunsEveryEngineHookEvenIfOneFails() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch started = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        try {
            PlaybackHealthGate.SessionKey first = new PlaybackHealthGate.SessionKey(6, "old");
            PlaybackHealthGate.SessionKey second = new PlaybackHealthGate.SessionKey(7, "new");
            adapter.activateSession(first);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    first, "playback", String.class, policy(), cancellation -> {
                        cancellation.onCancel(() -> {
                            calls.incrementAndGet();
                            throw new IllegalStateException("native stop dispatch failed");
                        });
                        cancellation.onCancel(calls::incrementAndGet);
                        started.countDown();
                        new CountDownLatch(1).await();
                        return "late";
                    }, (value, playbackSession) -> true);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            adapter.activateSession(second);
            assertEquals(2, calls.get());
            assertTrue(request.future.isCancelled());
        } finally {
            adapter.close();
        }
    }

    @Test public void differentModuleForSameSessionSupersedesInsteadOfSharingFuture() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch firstStarted = new CountDownLatch(1);
        try {
            PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(8, "same-session");
            adapter.activateSession(key);
            PlayerRecoveryAdapter.Request<String> first = adapter.requestRecovery(
                    key, "playback", String.class, policy(), cancellation -> {
                        firstStarted.countDown();
                        new CountDownLatch(1).await();
                        return "playback";
                    }, (value, playbackSession) -> true);
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));
            PlayerRecoveryAdapter.Request<Integer> second = adapter.requestRecovery(
                    key, "epg", Integer.class, policy(), cancellation -> 42, (value, playbackSession) -> value == 42);
            assertTrue(first.future.isCancelled());
            assertNotSame(first, second);
            assertEquals(Integer.valueOf(42), second.future.get(2, TimeUnit.SECONDS).value);
        } finally {
            adapter.close();
        }
    }

    @Test public void incompatibleResultTypeForSameModuleDoesNotReuseFuture() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch firstStarted = new CountDownLatch(1);
        try {
            PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(9, "same-session");
            adapter.activateSession(key);
            PlayerRecoveryAdapter.Request<String> first = adapter.requestRecovery(
                    key, "playback", String.class, policy(), cancellation -> {
                        firstStarted.countDown();
                        new CountDownLatch(1).await();
                        return "wrong-contract";
                    }, (value, playbackSession) -> true);
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));
            PlayerRecoveryAdapter.Request<Integer> second = adapter.requestRecovery(
                    key, "playback", Integer.class, policy(), cancellation -> 7, (value, playbackSession) -> value == 7);
            assertTrue(first.future.isCancelled());
            assertNotSame(first, second);
            assertEquals(Integer.valueOf(7), second.future.get(2, TimeUnit.SECONDS).value);
        } finally {
            adapter.close();
        }
    }

    @Test public void recoveryCanTransitionToItsReplacementPlaybackGeneration() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        try {
            PlaybackHealthGate.SessionKey original = new PlaybackHealthGate.SessionKey(10, "original");
            PlaybackHealthGate.SessionKey replacement = new PlaybackHealthGate.SessionKey(11, "replacement");
            AtomicReference<PlaybackHealthGate.SessionKey> verifiedSession = new AtomicReference<>();
            adapter.activateSession(original);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    original, "playback", String.class, policy(), cancellation -> {
                        assertTrue(cancellation.transitionPlaybackSession(replacement));
                        assertEquals(replacement, cancellation.playbackSession());
                        return "started";
                    }, (value, playbackSession) -> {
                        verifiedSession.set(playbackSession);
                        return "started".equals(value) && replacement.equals(playbackSession);
                    });
            assertTrue(request.future.get(2, TimeUnit.SECONDS).recovered());
            assertEquals(original, request.session);
            assertEquals(replacement, request.playbackSession());
            assertEquals(replacement, verifiedSession.get());
        } finally {
            adapter.close();
        }
    }

    @Test public void verificationRetriesDoNotRepeatPlayerStartSideEffect() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        AtomicInteger starts = new AtomicInteger();
        AtomicInteger verifications = new AtomicInteger();
        PlaybackHealthGate.SessionKey original = new PlaybackHealthGate.SessionKey(18, "original");
        PlaybackHealthGate.SessionKey replacement = new PlaybackHealthGate.SessionKey(19, "replacement");
        RecoveryPolicy twoAttempts = new RecoveryPolicy(2, 0, 0, 1.0d, 3, 1000);
        try {
            adapter.activateSession(original);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    original, "playback", String.class, twoAttempts, cancellation -> {
                        starts.incrementAndGet();
                        assertTrue(cancellation.transitionPlaybackSession(replacement));
                        return "started";
                    }, (value, playbackSession) -> {
                        assertEquals(replacement, playbackSession);
                        return verifications.incrementAndGet() >= 2 && "started".equals(value);
                    });
            RecoveryCoordinator.Result<String> result = request.future.get(2, TimeUnit.SECONDS);
            assertTrue(result.recovered());
            assertEquals(2, result.attempts);
            assertEquals(1, starts.get());
            assertEquals(2, verifications.get());
            assertEquals(replacement, request.playbackSession());
        } finally {
            adapter.close();
        }
    }

    @Test public void playbackGenerationCannotChangeAfterRecoveryTaskCompletes() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        AtomicReference<PlayerRecoveryAdapter.Cancellation> tokenRef = new AtomicReference<>();
        PlaybackHealthGate.SessionKey original = new PlaybackHealthGate.SessionKey(15, "original");
        PlaybackHealthGate.SessionKey replacement = new PlaybackHealthGate.SessionKey(16, "replacement");
        PlaybackHealthGate.SessionKey late = new PlaybackHealthGate.SessionKey(17, "late");
        try {
            adapter.activateSession(original);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    original, "playback", String.class, policy(), cancellation -> {
                        tokenRef.set(cancellation);
                        assertTrue(cancellation.transitionPlaybackSession(replacement));
                        return "started";
                    }, (value, playbackSession) -> {
                        assertEquals(replacement, playbackSession);
                        assertFalse(tokenRef.get().transitionPlaybackSession(late));
                        return true;
                    });
            assertTrue(request.future.get(2, TimeUnit.SECONDS).recovered());
            assertEquals(replacement, request.playbackSession());
        } finally {
            adapter.close();
        }
    }

    @Test public void userTuneAfterRecoveryTransitionCancelsTheOperation() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch transitioned = new CountDownLatch(1);
        CountDownLatch engineCancelled = new CountDownLatch(1);
        try {
            PlaybackHealthGate.SessionKey original = new PlaybackHealthGate.SessionKey(12, "original");
            PlaybackHealthGate.SessionKey replacement = new PlaybackHealthGate.SessionKey(13, "recovery-restart");
            PlaybackHealthGate.SessionKey userTune = new PlaybackHealthGate.SessionKey(14, "user-selected");
            adapter.activateSession(original);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    original, "playback", String.class, policy(), cancellation -> {
                        cancellation.onCancel(engineCancelled::countDown);
                        assertTrue(cancellation.transitionPlaybackSession(replacement));
                        transitioned.countDown();
                        new CountDownLatch(1).await();
                        return "late";
                    }, (value, playbackSession) -> true);
            assertTrue(transitioned.await(2, TimeUnit.SECONDS));
            assertEquals(replacement, request.playbackSession());
            adapter.activateSession(userTune);
            assertTrue(engineCancelled.await(2, TimeUnit.SECONDS));
            assertTrue(request.future.isCancelled());
        } finally {
            adapter.close();
        }
    }

    @Test public void duplicateRecoveryForSameSessionIsDeduplicated() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(4, "same");
            adapter.activateSession(key);
            PlayerRecoveryAdapter.RecoveryTask<String> task = cancellation -> {
                started.countDown();
                release.await();
                return "ok";
            };
            PlayerRecoveryAdapter.Request<String> one = adapter.requestRecovery(
                    key, "playback", String.class, policy(), task, (value, playbackSession) -> true);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            PlayerRecoveryAdapter.Request<String> two = adapter.requestRecovery(
                    key, "playback", String.class, policy(), task, (value, playbackSession) -> true);
            assertSame(one, two);
            release.countDown();
            assertTrue(one.future.get(2, TimeUnit.SECONDS).recovered());
        } finally {
            release.countDown();
            adapter.close();
        }
    }

    @Test public void engineCancellationHooksRunOutsideAdapterMonitor() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch competingSessionActivated = new CountDownLatch(1);
        AtomicReference<Boolean> lockWasFreeDuringHook = new AtomicReference<>(false);
        try {
            PlaybackHealthGate.SessionKey first = new PlaybackHealthGate.SessionKey(30, "first");
            PlaybackHealthGate.SessionKey second = new PlaybackHealthGate.SessionKey(31, "second");
            PlaybackHealthGate.SessionKey third = new PlaybackHealthGate.SessionKey(32, "third");
            adapter.activateSession(first);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    first, "playback", String.class, policy(), cancellation -> {
                        cancellation.onCancel(() -> {
                            Thread contender = new Thread(() -> {
                                adapter.activateSession(third);
                                competingSessionActivated.countDown();
                            }, "recovery-lock-probe");
                            contender.start();
                            try {
                                lockWasFreeDuringHook.set(
                                        competingSessionActivated.await(1, TimeUnit.SECONDS));
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        });
                        started.countDown();
                        new CountDownLatch(1).await();
                        return "late";
                    }, (value, playbackSession) -> true);
            assertTrue(started.await(2, TimeUnit.SECONDS));

            adapter.activateSession(second);

            assertTrue("a competing session must acquire the adapter while the hook runs",
                    lockWasFreeDuringHook.get());
            assertTrue(competingSessionActivated.await(2, TimeUnit.SECONDS));
            assertTrue(request.future.isCancelled());
        } finally {
            adapter.close();
        }
    }

    @Test public void cancellationBeforeWorkerStartsStillRunsRequestCleanup() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch blockerStarted = new CountDownLatch(1);
        CountDownLatch releaseBlocker = new CountDownLatch(1);
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator(), executor);
        AtomicInteger cleanupCalls = new AtomicInteger();
        try {
            executor.execute(() -> {
                blockerStarted.countDown();
                try { releaseBlocker.await(); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            });
            assertTrue(blockerStarted.await(2, TimeUnit.SECONDS));

            PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(40, "queued");
            adapter.activateSession(key);
            PlayerRecoveryAdapter.Request<String> request = adapter.requestRecovery(
                    key, "playback", String.class, policy(),
                    cancellation -> "must-not-run", (value, playbackSession) -> true);
            adapter.cancelCurrentRecovery();
            // Register after cancellation to exercise the race where the worker
            // never starts and no task-local cancellation hook could be installed.
            request.onCancel(cleanupCalls::incrementAndGet);

            assertTrue(request.future.isCancelled());
            assertEquals("request cleanup must run even though the recovery worker never started",
                    1, cleanupCalls.get());
            releaseBlocker.countDown();
        } finally {
            releaseBlocker.countDown();
            adapter.close();
            executor.shutdownNow();
        }
    }

}
