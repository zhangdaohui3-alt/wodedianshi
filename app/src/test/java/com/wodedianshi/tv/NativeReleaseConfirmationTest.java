package com.wodedianshi.tv;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class NativeReleaseConfirmationTest {
    @Test public void duplicateReleaseCannotHideFailure() {
        NativeReleaseConfirmation release = new NativeReleaseConfirmation();
        assertTrue(release.mayInitialize());
        assertTrue(release.beginRelease());
        release.finishRelease(false);
        assertFalse(release.beginRelease());
        assertFalse(release.isConfirmed());
        release.finishRelease(true);
        assertFalse(release.isConfirmed());
        assertFalse(release.mayInitialize());
    }

    @Test public void inFlightReleaseNeverCountsAsSuccess() {
        NativeReleaseConfirmation release = new NativeReleaseConfirmation();
        assertTrue(release.beginRelease());
        assertFalse(release.beginRelease());
        assertFalse(release.isConfirmed());
        assertFalse(release.mayInitialize());
        release.finishRelease(true);
        assertTrue(release.isConfirmed());
        assertFalse(release.beginRelease());
        assertFalse(release.mayInitialize());
    }

    @Test public void concurrentReleaseCallbacksCanBeginOnlyOneTeardown() throws Exception {
        final NativeReleaseConfirmation release = new NativeReleaseConfirmation();
        final int contenders = 16;
        final CountDownLatch ready = new CountDownLatch(contenders);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger winners = new AtomicInteger();
        Thread[] threads = new Thread[contenders];

        for (int i = 0; i < contenders; i++) {
            threads[i] = new Thread(() -> {
                ready.countDown();
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (release.beginRelease()) winners.incrementAndGet();
            });
            threads[i].start();
        }

        ready.await();
        start.countDown();
        for (Thread thread : threads) thread.join();

        assertEquals(1, winners.get());
        assertFalse(release.mayInitialize());
        assertFalse(release.isConfirmed());
    }
}
