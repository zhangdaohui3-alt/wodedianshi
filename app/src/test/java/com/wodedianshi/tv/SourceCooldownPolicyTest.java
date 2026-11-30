package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceCooldownPolicyTest {
    @Test public void expirationAddsNormalDuration() {
        assertEquals(1500L, SourceCooldownPolicy.expirationTime(1000L, 500L));
    }

    @Test public void expirationSaturatesInsteadOfWrapping() {
        assertEquals(Long.MAX_VALUE,
                SourceCooldownPolicy.expirationTime(Long.MAX_VALUE - 5L, 10L));
        assertEquals(Long.MAX_VALUE,
                SourceCooldownPolicy.expirationTime(Long.MAX_VALUE, Long.MAX_VALUE));
    }

    @Test public void nonPositiveDurationDoesNotCreateFutureCooldown() {
        assertEquals(100L, SourceCooldownPolicy.expirationTime(100L, 0L));
        assertEquals(100L, SourceCooldownPolicy.expirationTime(100L, -5L));
    }

    @Test public void cooldownExpiresAtBoundary() {
        assertTrue(SourceCooldownPolicy.isActive(101L, 100L));
        assertFalse(SourceCooldownPolicy.isActive(100L, 100L));
        assertFalse(SourceCooldownPolicy.isActive(99L, 100L));
    }
}
