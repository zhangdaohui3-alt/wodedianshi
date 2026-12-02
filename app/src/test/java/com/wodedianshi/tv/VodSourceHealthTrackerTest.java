package com.wodedianshi.tv;

import org.junit.Test;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

public class VodSourceHealthTrackerTest {
    @Test public void opensAfterRepeatedFailuresAndAllowsOnlyOneRecoveryProbe() {
        AtomicLong now=new AtomicLong(1000L);
        VodSourceHealthTracker tracker=new VodSourceHealthTracker(2,100L,1000L,now::get);
        assertTrue(tracker.tryAcquire("source-a"));
        tracker.recordFailure("source-a",VodSourceHealthTracker.FailureKind.TIMEOUT);
        assertTrue(tracker.tryAcquire("source-a"));
        tracker.recordFailure("source-a",VodSourceHealthTracker.FailureKind.NETWORK);
        assertFalse(tracker.tryAcquire("source-a"));
        assertEquals(VodSourceHealthTracker.Availability.OPEN,
                tracker.snapshot("source-a").availability);
        now.addAndGet(100L);
        assertTrue(tracker.tryAcquire("source-a"));
        assertFalse(tracker.tryAcquire("source-a"));
        tracker.recordProbeSuccess("source-a",250L);
        assertEquals(VodSourceHealthTracker.Availability.HEALTHY,
                tracker.snapshot("source-a").availability);
        assertFalse(tracker.snapshot("source-a").playbackVerified);
    }

    @Test public void playbackVerificationIsSeparateFromSourceReachability() {
        VodSourceHealthTracker tracker=new VodSourceHealthTracker();
        tracker.recordProbeSuccess("source-b",100L);
        assertTrue(tracker.snapshot("source-b").probeSucceeded);
        assertFalse(tracker.snapshot("source-b").playbackVerified);
        tracker.recordPlaybackSuccess("source-b",800L);
        assertTrue(tracker.snapshot("source-b").playbackVerified);
        assertEquals(450L,tracker.snapshot("source-b").averageLatencyMillis);
    }

    @Test public void invalidConfigurationDisablesUntilExplicitReset() {
        VodSourceHealthTracker tracker=new VodSourceHealthTracker();
        tracker.recordFailure("source-c",VodSourceHealthTracker.FailureKind.INVALID_CONFIG);
        assertFalse(tracker.tryAcquire("source-c"));
        assertEquals(VodSourceHealthTracker.Availability.DISABLED,
                tracker.snapshot("source-c").availability);
        tracker.reset("source-c");
        assertTrue(tracker.tryAcquire("source-c"));
    }

    @Test public void startupProbeRecoversReachabilityWithoutClaimingPlaybackVerification() {
        AtomicLong now=new AtomicLong(1000L);
        VodSourceHealthTracker tracker=new VodSourceHealthTracker(3,100L,1000L,now::get);
        tracker.recordFailure("source-startup",VodSourceHealthTracker.FailureKind.PLAYBACK);
        now.addAndGet(50L);
        tracker.recordProbeSuccess("source-startup",0L);
        VodSourceHealthTracker.Snapshot snapshot=tracker.snapshot("source-startup");
        assertEquals(0,snapshot.consecutiveFailures);
        assertEquals(VodSourceHealthTracker.Availability.HEALTHY,snapshot.availability);
        assertFalse(snapshot.playbackVerified);
        assertTrue(snapshot.probeSucceeded);
    }

    @Test public void verifiedPlaybackSuccessClearsPreviousFailureState() {
        AtomicLong now=new AtomicLong(1000L);
        VodSourceHealthTracker tracker=new VodSourceHealthTracker(3,100L,1000L,now::get);
        tracker.recordFailure("source-success",VodSourceHealthTracker.FailureKind.TIMEOUT);
        assertEquals(1,tracker.snapshot("source-success").consecutiveFailures);
        now.addAndGet(50L);
        tracker.recordPlaybackSuccess("source-success",200L);
        VodSourceHealthTracker.Snapshot snapshot=tracker.snapshot("source-success");
        assertEquals(0,snapshot.consecutiveFailures);
        assertEquals(0L,snapshot.lastFailureAtMillis);
        assertEquals("",snapshot.lastFailure);
        assertEquals(VodSourceHealthTracker.Availability.HEALTHY,snapshot.availability);
    }

    @Test public void cooldownGrowsAndIsCapped() {
        AtomicLong now=new AtomicLong(0L);
        VodSourceHealthTracker tracker=new VodSourceHealthTracker(1,10L,25L,now::get);
        tracker.recordFailure("source-d",VodSourceHealthTracker.FailureKind.TIMEOUT);
        assertFalse(tracker.tryAcquire("source-d"));
        now.addAndGet(10L);
        assertTrue(tracker.tryAcquire("source-d"));
        tracker.recordFailure("source-d",VodSourceHealthTracker.FailureKind.TIMEOUT);
        assertFalse(tracker.tryAcquire("source-d"));
        now.addAndGet(20L);
        assertTrue(tracker.tryAcquire("source-d"));
        tracker.recordFailure("source-d",VodSourceHealthTracker.FailureKind.TIMEOUT);
        assertFalse(tracker.tryAcquire("source-d"));
        now.addAndGet(25L);
        assertTrue(tracker.tryAcquire("source-d"));
    }
    @Test public void persistedCooldownAndDisabledStateSurviveTrackerRecreation() {
        AtomicLong now=new AtomicLong(5000L);
        VodSourceHealthTracker restored=new VodSourceHealthTracker(2,100L,1000L,now::get);
        restored.restorePersisted("source-persisted",2,3000L,4900L,5100L,"TIMEOUT");
        assertEquals(VodSourceHealthTracker.Availability.OPEN,
                restored.snapshot("source-persisted").availability);
        assertFalse(restored.tryAcquire("source-persisted"));
        now.set(5100L);
        assertTrue(restored.tryAcquire("source-persisted"));

        restored.restorePersisted("source-disabled",1,0L,4000L,0L,"INVALID_CONFIG");
        assertEquals(VodSourceHealthTracker.Availability.DISABLED,
                restored.snapshot("source-disabled").availability);
        assertFalse(restored.tryAcquire("source-disabled"));
    }

}
