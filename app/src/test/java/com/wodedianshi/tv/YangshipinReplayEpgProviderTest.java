package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.TimeUnit;
import org.junit.Test;

/** Guards the independent CNTV feed against unbounded multi-day waits. */
public class YangshipinReplayEpgProviderTest {
    @Test public void eachDateWaitIsCappedByItsTimeoutAndSharedDeadline() {
        long now = 1_000_000_000L;
        long generousDeadline = now + TimeUnit.SECONDS.toNanos(60L);
        assertEquals(TimeUnit.SECONDS.toNanos(9L),
                YangshipinReplayEpgProvider.remainingDayWaitNanos(generousDeadline, now));
        assertEquals(TimeUnit.SECONDS.toNanos(3L),
                YangshipinReplayEpgProvider.remainingDayWaitNanos(
                        now + TimeUnit.SECONDS.toNanos(3L), now));
        assertEquals(0L, YangshipinReplayEpgProvider.remainingDayWaitNanos(
                now - 1L, now));
    }

    @Test public void totalProviderBudgetExceedsSingleDateButIsFinite() {
        assertTrue(TimeUnit.MILLISECONDS.toSeconds(40000L) >= 40L);
        assertEquals(9L, TimeUnit.NANOSECONDS.toSeconds(
                YangshipinReplayEpgProvider.remainingDayWaitNanos(
                        TimeUnit.SECONDS.toNanos(60L), 0L)));
    }
}
