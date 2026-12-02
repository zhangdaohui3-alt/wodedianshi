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
                    }, value -> true);
            assertTrue(request.future.get(2, TimeUnit.SECONDS).recovered());
            assertNotEquals(caller, worker.get());
            assertEquals("player-recovery", worker.get());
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
                    }, value -> true);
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
                    }, value -> true);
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
                    }, value -> true);
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));
            PlayerRecoveryAdapter.Request<Integer> second = adapter.requestRecovery(
                    key, "epg", Integer.class, policy(), cancellation -> 42, value -> value == 42);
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
                    }, value -> true);
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));
            PlayerRecoveryAdapter.Request<Integer> second = adapter.requestRecovery(
                    key, "playback", Integer.class, policy(), cancellation -> 7, value -> value == 7);
            assertTrue(first.future.isCancelled());
            assertNotSame(first, second);
            assertEquals(Integer.valueOf(7), second.future.get(2, TimeUnit.SECONDS).value);
        } finally {
            adapter.close();
        }
    }

    @Test public void moduleIdWhitespaceIsNormalizedForDeduplicationAndCoordinatorKey() throws Exception {
        PlayerRecoveryAdapter adapter = new PlayerRecoveryAdapter(new RecoveryCoordinator());
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            PlaybackHealthGate.SessionKey key = new PlaybackHealthGate.SessionKey(10, "normalized-module");
            adapter.activateSession(key);
            PlayerRecoveryAdapter.RecoveryTask<String> task = cancellation -> {
                started.countDown();
                release.await();
                return "ok";
            };
            PlayerRecoveryAdapter.Request<String> one = adapter.requestRecovery(
                    key, "  playback  ", String.class, policy(), task, value -> true);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertEquals("playback", one.moduleId);
            PlayerRecoveryAdapter.Request<String> two = adapter.requestRecovery(
                    key, "playback", String.class, policy(), task, value -> true);
            assertSame(one, two);
            release.countDown();
            assertTrue(one.future.get(2, TimeUnit.SECONDS).recovered());
        } finally {
            release.countDown();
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
                    key, "playback", String.class, policy(), task, value -> true);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            PlayerRecoveryAdapter.Request<String> two = adapter.requestRecovery(
                    key, "playback", String.class, policy(), task, value -> true);
            assertSame(one, two);
            release.countDown();
            assertTrue(one.future.get(2, TimeUnit.SECONDS).recovered());
        } finally {
            release.countDown();
            adapter.close();
        }
    }
}
