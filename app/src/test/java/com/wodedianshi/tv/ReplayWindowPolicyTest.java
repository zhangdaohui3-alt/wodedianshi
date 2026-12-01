package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayWindowPolicyTest {
    private static final long HOUR = 60L * 60L * 1000L;
    private static final long NOW = 48L * HOUR;

    @Test public void completedProgrammeInsideRetentionIsAvailable() {
        ReplayWindowPolicy.Window window = ReplayWindowPolicy.resolve(
                NOW, 40L * HOUR, 41L * HOUR, 24L * HOUR, true);
        assertEquals(ReplayWindowPolicy.Status.AVAILABLE, window.status);
        assertEquals(40L * HOUR, window.startMillis);
        assertEquals(41L * HOUR, window.endMillis);
        assertTrue(window.isAvailable());
    }

    @Test public void ongoingProgrammeIsClippedAtCurrentTime() {
        ReplayWindowPolicy.Window window = ReplayWindowPolicy.resolve(
                NOW, 47L * HOUR, 50L * HOUR, 24L * HOUR, true);
        assertEquals(ReplayWindowPolicy.Status.AVAILABLE, window.status);
        assertEquals(47L * HOUR, window.startMillis);
        assertEquals(NOW, window.endMillis);
    }

    @Test public void programmeCrossingRetentionCutoffIsPartiallyAvailable() {
        ReplayWindowPolicy.Window window = ReplayWindowPolicy.resolve(
                NOW, 20L * HOUR, 30L * HOUR, 24L * HOUR, true);
        assertEquals(ReplayWindowPolicy.Status.AVAILABLE, window.status);
        assertEquals(24L * HOUR, window.startMillis);
        assertEquals(30L * HOUR, window.endMillis);
    }

    @Test public void programmeEndingAtRetentionCutoffIsUnavailable() {
        ReplayWindowPolicy.Window window = ReplayWindowPolicy.resolve(
                NOW, 20L * HOUR, 24L * HOUR, 24L * HOUR, true);
        assertEquals(ReplayWindowPolicy.Status.OUTSIDE_RETENTION, window.status);
        assertFalse(window.isAvailable());
    }

    @Test public void futureProgrammeIsNotAvailable() {
        ReplayWindowPolicy.Window window = ReplayWindowPolicy.resolve(
                NOW, NOW, NOW + HOUR, 24L * HOUR, true);
        assertEquals(ReplayWindowPolicy.Status.PROGRAMME_NOT_STARTED, window.status);
    }

    @Test public void channelCapabilityMustBeExplicitlyEnabled() {
        ReplayWindowPolicy.Window window = ReplayWindowPolicy.resolve(
                NOW, 40L * HOUR, 41L * HOUR, 24L * HOUR, false);
        assertEquals(ReplayWindowPolicy.Status.CHANNEL_REPLAY_DISABLED, window.status);
    }

    @Test public void malformedIntervalsAndRetentionAreRejected() {
        assertEquals(ReplayWindowPolicy.Status.INVALID_TIME_WINDOW,
                ReplayWindowPolicy.resolve(NOW, 40L * HOUR, 40L * HOUR,
                        24L * HOUR, true).status);
        assertEquals(ReplayWindowPolicy.Status.INVALID_RETENTION,
                ReplayWindowPolicy.resolve(NOW, 40L * HOUR, 41L * HOUR,
                        0L, true).status);
    }

    @Test public void retentionSubtractionDoesNotOverflow() {
        ReplayWindowPolicy.Window window = ReplayWindowPolicy.resolve(
                1L, 0L, 1L, Long.MAX_VALUE, true);
        assertEquals(ReplayWindowPolicy.Status.AVAILABLE, window.status);
        assertEquals(0L, window.startMillis);
        assertEquals(1L, window.endMillis);
    }
}
