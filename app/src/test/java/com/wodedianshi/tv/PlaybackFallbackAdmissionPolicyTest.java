package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackFallbackAdmissionPolicyTest {
    @Test public void allowsOnlyEligibleLiveFallback() {
        assertTrue(PlaybackFallbackAdmissionPolicy.canBegin(
                false, false, true, false, true, true));
    }

    @Test public void rejectsLockedVodStoppedOrRepeatedFallback() {
        assertFalse(PlaybackFallbackAdmissionPolicy.canBegin(true, false, true, false, true, true));
        assertFalse(PlaybackFallbackAdmissionPolicy.canBegin(false, true, true, false, true, true));
        assertFalse(PlaybackFallbackAdmissionPolicy.canBegin(false, false, false, false, true, true));
        assertFalse(PlaybackFallbackAdmissionPolicy.canBegin(false, false, true, true, true, true));
    }

    @Test public void rejectsMissingChannelOrSource() {
        assertFalse(PlaybackFallbackAdmissionPolicy.canBegin(false, false, true, false, false, true));
        assertFalse(PlaybackFallbackAdmissionPolicy.canBegin(false, false, true, false, true, false));
    }

    @Test public void requiresConfirmedNativeTeardownBeforeAcquiringNextEngine() {
        assertTrue(PlaybackFallbackAdmissionPolicy.canAcquireAfterRelease(false, false, 0));
        assertFalse(PlaybackFallbackAdmissionPolicy.canAcquireAfterRelease(true, false, 0));
        assertFalse(PlaybackFallbackAdmissionPolicy.canAcquireAfterRelease(false, true, 0));
        assertFalse(PlaybackFallbackAdmissionPolicy.canAcquireAfterRelease(false, false, 1));
        assertFalse(PlaybackFallbackAdmissionPolicy.canAcquireAfterRelease(false, false, -1) == false);
    }
}
