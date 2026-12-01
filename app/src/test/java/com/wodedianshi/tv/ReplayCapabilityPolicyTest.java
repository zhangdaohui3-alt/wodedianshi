package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayCapabilityPolicyTest {
    @Test public void explicitValidCapabilityIsEnabledAndNormalized() {
        ReplayCapabilityPolicy.Capability result = ReplayCapabilityPolicy.resolve(
                " provider-a ", " channel-cctv1 ", " resolver-v1 ", 24L * 60L * 60L * 1000L, true);
        assertEquals(ReplayCapabilityPolicy.Status.ENABLED, result.status);
        assertEquals("provider-a", result.providerId);
        assertEquals("channel-cctv1", result.channelId);
        assertEquals("resolver-v1", result.resolverId);
        assertEquals(86400000L, result.retentionMillis);
        assertTrue(result.isEnabled());
    }

    @Test public void unknownCapabilityFailsClosed() {
        ReplayCapabilityPolicy.Capability result = ReplayCapabilityPolicy.resolve(
                "provider-a", "channel-a", "resolver-a", 86400000L, false);
        assertEquals(ReplayCapabilityPolicy.Status.UNKNOWN_OR_DISABLED, result.status);
        assertFalse(result.isEnabled());
        assertEquals(0L, result.retentionMillis);
    }

    @Test public void invalidFieldsAreRejectedIndividually() {
        assertEquals(ReplayCapabilityPolicy.Status.INVALID_PROVIDER,
                ReplayCapabilityPolicy.resolve("", "channel-a", "resolver-a", 1L, true).status);
        assertEquals(ReplayCapabilityPolicy.Status.INVALID_CHANNEL,
                ReplayCapabilityPolicy.resolve("provider-a", " ", "resolver-a", 1L, true).status);
        assertEquals(ReplayCapabilityPolicy.Status.INVALID_RETENTION,
                ReplayCapabilityPolicy.resolve("provider-a", "channel-a", "resolver-a", 0L, true).status);
        assertEquals(ReplayCapabilityPolicy.Status.INVALID_RESOLVER,
                ReplayCapabilityPolicy.resolve("provider-a", "channel-a", null, 1L, true).status);
    }

    @Test public void retentionCannotBeNegativeOrZeroAndOverflowIsNotCalculatedHere() {
        assertEquals(ReplayCapabilityPolicy.Status.INVALID_RETENTION,
                ReplayCapabilityPolicy.resolve("provider-a", "channel-a", "resolver-a", -1L, true).status);
        ReplayCapabilityPolicy.Capability large = ReplayCapabilityPolicy.resolve(
                "provider-a", "channel-a", "resolver-a", Long.MAX_VALUE, true);
        assertTrue(large.isEnabled());
        assertEquals(Long.MAX_VALUE, large.retentionMillis);
    }

    @Test public void disabledCapabilityDoesNotExposePositiveRetention() {
        ReplayCapabilityPolicy.Capability result = ReplayCapabilityPolicy.resolve(
                "provider-a", "channel-a", "resolver-a", 1000L, false);
        assertEquals(0L, result.retentionMillis);
    }
}
