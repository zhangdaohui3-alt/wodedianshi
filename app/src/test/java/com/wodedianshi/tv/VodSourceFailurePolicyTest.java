package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSourceFailurePolicyTest {
    @Test public void recordsNormalNetworkTimeouts() {
        assertTrue(VodSourceFailurePolicy.shouldRecordFailure(false, false, false));
    }

    @Test public void ignoresUserCancellation() {
        assertFalse(VodSourceFailurePolicy.shouldRecordFailure(false, true, false));
    }

    @Test public void ignoresStoppedWorkManagerJobs() {
        assertFalse(VodSourceFailurePolicy.shouldRecordFailure(true, false, false));
    }

    @Test public void ignoresFailuresDuringForegroundPlayback() {
        assertFalse(VodSourceFailurePolicy.shouldRecordFailure(false, false, true));
    }

    @Test public void ignoresCombinedCancellationAndPlayback() {
        assertFalse(VodSourceFailurePolicy.shouldRecordFailure(true, true, true));
    }
}
