package com.wodedianshi.tv;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VodSpiderRuntimeShutdownTest {
    @Test public void blockedInvocationDoesNotBlockCloseCallerIndefinitely() throws Exception {
        final Object invocationLock = new Object();
        final CountDownLatch teardownRan = new CountDownLatch(1);
        final AtomicBoolean returned = new AtomicBoolean();

        synchronized (invocationLock) {
            boolean completed = VodSpiderRuntimeShutdown.closeAfterInvocation(
                    invocationLock, teardownRan::countDown, 50L);
            assertFalse("close must report deferred cleanup while invocation owns the lock",
                    completed);
            returned.set(true);
            assertTrue("close caller must return while third-party invocation remains blocked",
                    returned.get());
            assertFalse("teardown must not run concurrently with the active invocation",
                    teardownRan.await(50L, TimeUnit.MILLISECONDS));
        }

        assertTrue("deferred teardown must run after the invocation releases its lock",
                teardownRan.await(2L, TimeUnit.SECONDS));
    }

    @Test public void idleRuntimeTeardownCompletesWithinBoundedWait() {
        final CountDownLatch teardownRan = new CountDownLatch(1);
        boolean completed = VodSpiderRuntimeShutdown.closeAfterInvocation(
                new Object(), teardownRan::countDown, 2000L);
        assertTrue("idle runtime teardown should complete promptly", completed);
        assertTrue("teardown callback must run", teardownRan.getCount() == 0L);
    }
}
