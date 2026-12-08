package com.wodedianshi.domain.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayPlaybackHealthPolicyTest {
    private ReplayPlaybackHealthPolicy.Failure evaluate(boolean firstFrame,
            boolean playWhenReady, boolean buffering, boolean ready, long now,
            long started, long progress) {
        return ReplayPlaybackHealthPolicy.evaluate(firstFrame,playWhenReady,
                buffering,ready,now,started,progress,60000L,45000L,90000L);
    }

    @Test public void startupTimeoutOnlyWhilePlaybackIsRequested() {
        assertEquals(ReplayPlaybackHealthPolicy.Failure.NONE,
                evaluate(false,false,false,false,70000L,0L,0L));
        assertEquals(ReplayPlaybackHealthPolicy.Failure.STARTUP_TIMEOUT,
                evaluate(false,true,false,false,60000L,0L,0L));
    }

    @Test public void readyPlaybackStallHasItsOwnThreshold() {
        assertEquals(ReplayPlaybackHealthPolicy.Failure.NONE,
                evaluate(true,true,false,true,44999L,0L,0L));
        assertEquals(ReplayPlaybackHealthPolicy.Failure.PLAYBACK_STALLED,
                evaluate(true,true,false,true,45000L,0L,0L));
    }

    @Test public void bufferingTimeoutIsLongerThanReadyStall() {
        assertEquals(ReplayPlaybackHealthPolicy.Failure.NONE,
                evaluate(true,true,true,false,89999L,0L,0L));
        assertEquals(ReplayPlaybackHealthPolicy.Failure.BUFFERING_TIMEOUT,
                evaluate(true,true,true,false,90000L,0L,0L));
    }

    @Test public void pausedReplayNeverTripsAStallOrBufferingTimeout() {
        assertEquals(ReplayPlaybackHealthPolicy.Failure.NONE,
                evaluate(true,false,false,true,100000L,0L,0L));
        assertEquals(ReplayPlaybackHealthPolicy.Failure.NONE,
                evaluate(true,false,true,false,100000L,0L,0L));
    }

    @Test public void progressClockIsMonotonicAndNegativeElapsedIsClamped() {
        assertEquals(ReplayPlaybackHealthPolicy.Failure.NONE,
                evaluate(true,true,false,true,10000L,0L,12000L));
    }
}
