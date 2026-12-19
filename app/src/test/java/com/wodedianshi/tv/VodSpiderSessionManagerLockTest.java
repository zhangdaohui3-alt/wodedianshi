package com.wodedianshi.tv;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VodSpiderSessionManagerLockTest {
    @Test public void openAndCloseShareOneStableLockPerSource() {
        Map<String, Object> locks = new HashMap<>();

        Object firstOpen = VodSpiderSessionManager.getOrCreateSourceLock(locks, "source-a");
        Object close = VodSpiderSessionManager.getOrCreateSourceLock(locks, "source-a");
        Object otherSource = VodSpiderSessionManager.getOrCreateSourceLock(locks, "source-b");

        assertNotNull(firstOpen);
        assertSame(firstOpen, close);
        assertNotSame(firstOpen, otherSource);
    }



    @Test public void differentSourcesWithSameCatVodSiteKeyShareNamespaceLock() {
        Map<String, Object> namespaces = new HashMap<>();

        Object sourceA = VodSpiderSessionManager.getOrCreateSourceLock(namespaces, "catvod-site-key");
        Object sourceB = VodSpiderSessionManager.getOrCreateSourceLock(namespaces, "catvod-site-key");
        Object unrelatedNamespace = VodSpiderSessionManager.getOrCreateSourceLock(namespaces, "another-site-key");

        assertSame(sourceA, sourceB);
        assertNotSame(sourceA, unrelatedNamespace);
    }


    @Test public void sameNamespaceLockSerializesDifferentSourceOwners() throws Exception {
        final Map<String, Object> namespaceLocks = new HashMap<>();
        final Object sourceA = VodSpiderSessionManager.getOrCreateSourceLock(
                namespaceLocks, "shared-catvod-key");
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final CountDownLatch secondStarted = new CountDownLatch(1);
        final CountDownLatch secondEntered = new CountDownLatch(1);

        Thread first = new Thread(new Runnable() {
            @Override public void run() {
                synchronized (sourceA) {
                    firstEntered.countDown();
                    try { releaseFirst.await(); }
                    catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        });
        Thread second = new Thread(new Runnable() {
            @Override public void run() {
                Object sourceB = VodSpiderSessionManager.getOrCreateSourceLock(
                        namespaceLocks, "shared-catvod-key");
                secondStarted.countDown();
                synchronized (sourceB) {
                    secondEntered.countDown();
                }
            }
        });

        first.start();
        assertTrue(firstEntered.await(2, TimeUnit.SECONDS));
        second.start();
        assertTrue(secondStarted.await(2, TimeUnit.SECONDS));
        assertFalse(secondEntered.await(100, TimeUnit.MILLISECONDS));
        releaseFirst.countDown();
        assertTrue(secondEntered.await(2, TimeUnit.SECONDS));
        first.join(2000);
        second.join(2000);
        assertFalse(first.isAlive());
        assertFalse(second.isAlive());
    }

    @Test public void detachedShutdownContinuesAfterOneRuntimeFails() {
        final AtomicInteger closed = new AtomicInteger();
        AutoCloseable broken = new AutoCloseable() {
            @Override public void close() throws Exception {
                closed.incrementAndGet();
                throw new Exception("simulated shutdown failure");
            }
        };
        AutoCloseable healthy = new AutoCloseable() {
            @Override public void close() {
                closed.incrementAndGet();
            }
        };

        VodSpiderSessionManager.closeDetachedRuntimes(Arrays.asList(broken, healthy));

        org.junit.Assert.assertEquals(2, closed.get());
    }

    @Test public void invalidSourceIdentityIsRejected() {
        try {
            VodSpiderSessionManager.getOrCreateSourceLock(new HashMap<String, Object>(), " ");
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("blank source identity must be rejected");
    }
}
