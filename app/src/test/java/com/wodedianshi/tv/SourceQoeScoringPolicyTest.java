package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceQoeScoringPolicyTest {
    @Test public void oneOldFailureIsNormalizedByTotalAttempts() {
        double sparse = SourceQoeScoringPolicy.adjustment(2, 1, 1, 0, 1, 0, 0L, 0L, 0);
        double established = SourceQoeScoringPolicy.adjustment(20, 19, 19, 10, 1, 0, 0L, 0L, 0);
        assertTrue(established > sparse);
    }

    @Test public void bufferingPenaltyIsNormalizedByAttempts() {
        double frequent = SourceQoeScoringPolicy.adjustment(2, 2, 2, 1, 0, 1, 0L, 0L, 0);
        double occasional = SourceQoeScoringPolicy.adjustment(20, 20, 20, 10, 0, 1, 0L, 0L, 0);
        assertTrue(occasional > frequent);
    }

    @Test public void renderedFramesAndStablePlaybackRewardRealPlayback() {
        double readyOnly = SourceQoeScoringPolicy.adjustment(10, 10, 0, 0, 0, 0, 1000L, 0L, 0);
        double renderedAndStable = SourceQoeScoringPolicy.adjustment(10, 10, 10, 8, 0, 0, 1000L, 500L, 0);
        assertTrue(renderedAndStable > readyOnly);
    }

    @Test public void codecWarningsRemainSmallAndNeverBecomeFailures() {
        double clean = SourceQoeScoringPolicy.adjustment(4, 4, 4, 2, 0, 0, 1000L, 500L, 0);
        double warning = SourceQoeScoringPolicy.adjustment(4, 4, 4, 2, 0, 0, 1000L, 500L, 1);
        assertTrue(clean > warning);
        assertTrue(clean - warning <= 2.01d);
    }

    @Test public void invalidCountsAreBoundedAndEmptyHistoryIsNeutral() {
        assertEquals(0.0d, SourceQoeScoringPolicy.adjustment(0, 5, 5, 5, 5, 5, 0L, 0L, 0), 0.0d);
        double bounded = SourceQoeScoringPolicy.adjustment(2, 20, 20, 20, -1, -1, -1L, -1L, -1);
        double maximum = SourceQoeScoringPolicy.adjustment(2, 2, 2, 2, 0, 0, 0L, 0L, 0);
        assertEquals(maximum, bounded, 0.0d);
    }

    @Test public void excessiveSuccessAndFailureCountersAreClampedToAttemptCount() {
        double valid = SourceQoeScoringPolicy.adjustment(3, 3, 3, 3, 0, 0, 0L, 0L, 0);
        double excessive = SourceQoeScoringPolicy.adjustment(3, 99, 99, 99, -10, -5, 0L, 0L, -4);
        assertEquals(valid, excessive, 0.0d);
    }

    @Test public void latencyPenaltiesHaveDefinedUpperBounds() {
        double slow = SourceQoeScoringPolicy.adjustment(10, 10, 10, 10, 0, 0, 24000L, 36000L, 0);
        double extreme = SourceQoeScoringPolicy.adjustment(10, 10, 10, 10, 0, 0, 900000L, 900000L, 0);
        assertEquals(slow, extreme, 0.0d);
    }

    @Test public void failureAndBufferPenaltiesAreCappedAtOneRate() {
        double capped = SourceQoeScoringPolicy.adjustment(4, 4, 4, 4, 4, 4, 0L, 0L, 0);
        double excessive = SourceQoeScoringPolicy.adjustment(4, 4, 4, 4, 40, 40, 0L, 0L, 0);
        assertEquals(capped, excessive, 0.0d);
    }

    @Test public void codecWarningPenaltyIsBoundedAndNegativeWarningsNeutral() {
        double clean = SourceQoeScoringPolicy.adjustment(5, 5, 5, 5, 0, 0, 0L, 0L, 0);
        double negative = SourceQoeScoringPolicy.adjustment(5, 5, 5, 5, 0, 0, 0L, 0L, -1);
        double extreme = SourceQoeScoringPolicy.adjustment(5, 5, 5, 5, 0, 0, 0L, 0L, 1000);
        assertEquals(clean, negative, 0.0d);
        assertTrue(clean - extreme <= 60.0d);
        assertTrue(clean > extreme);
    }


    @Test public void firstFrameEvidenceAndStableEvidenceAreMonotonic() {
        double firstFrame = SourceQoeScoringPolicy.adjustment(8, 8, 4, 0, 0, 0, 0L, 0L, 0);
        double stable = SourceQoeScoringPolicy.adjustment(8, 8, 8, 4, 0, 0, 0L, 0L, 0);
        assertTrue(stable > firstFrame);
    }

    @Test public void lowerLatencyCannotLowerScoreWithSameSuccessEvidence() {
        double fast = SourceQoeScoringPolicy.adjustment(6, 6, 6, 6, 0, 0, 1000L, 1000L, 0);
        double slower = SourceQoeScoringPolicy.adjustment(6, 6, 6, 6, 0, 0, 4000L, 4000L, 0);
        assertTrue(fast > slower);
    }

}
