package com.github.catvod.net;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class NetMapCompatibilityTest {
    @Test public void boundedMapPreservesInputOrderWhenWorkersFinishOutOfOrder() throws Exception {
        try (Net net = new Net()) {
            List<Integer> result = net.map(Arrays.asList(0,1,2,3,4,5), (value, index) -> {
                Thread.sleep((5 - value) * 5L);
                return value * value;
            }, 2);
            assertEquals(Arrays.asList(0,1,4,9,16,25), result);
        }
    }

    @Test public void mapNeverExceedsConfiguredConcurrency() throws Exception {
        try (Net net = new Net()) {
            AtomicInteger active = new AtomicInteger();
            AtomicInteger maximum = new AtomicInteger();
            List<Integer> result = net.map(Arrays.asList(0,1,2,3,4,5,6,7), (value, index) -> {
                int now = active.incrementAndGet();
                maximum.accumulateAndGet(now, Math::max);
                try { Thread.sleep(10L); return value; }
                finally { active.decrementAndGet(); }
            }, 3);
            assertEquals(Arrays.asList(0,1,2,3,4,5,6,7), result);
            assertTrue(maximum.get() <= 3);
            assertTrue(maximum.get() >= 2);
        }
    }

    @Test public void mapperFailureIsPropagatedAndDoesNotHang() throws Exception {
        try (Net net = new Net()) {
            try {
                net.map(Arrays.asList(0,1,2,3), (value, index) -> {
                    if (value == 2) throw new IllegalStateException("expected");
                    Thread.sleep(5L);
                    return value;
                }, 2);
                fail("mapper failure must propagate");
            } catch (IllegalStateException expected) {
                assertEquals("expected", expected.getMessage());
            }
        }
    }
}
