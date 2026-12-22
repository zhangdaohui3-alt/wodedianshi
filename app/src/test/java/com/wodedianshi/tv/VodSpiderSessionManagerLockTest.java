package com.wodedianshi.tv;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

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

    @Test public void exposesManagedDanmakuSubscriptionEntryPoint() throws Exception {
        java.lang.reflect.Method method = VodSpiderSessionManager.class.getMethod("danmaku",
                VodSpiderSiteConfig.class, String.class, java.util.function.Consumer.class);
        assertSame(AutoCloseable.class, method.getReturnType());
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
