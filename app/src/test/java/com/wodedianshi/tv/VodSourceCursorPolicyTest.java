package com.wodedianshi.tv;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class VodSourceCursorPolicyTest {
    @Test public void followsStableIdentityAfterRegistryReordering() {
        List<String> reordered = Arrays.asList("source-c", "source-a", "source-b");
        assertEquals(2, VodSourceCursorPolicy.startIndex(reordered, "source-b"));
    }

    @Test public void removedCursorRestartsSafelyInsteadOfUsingStaleIndex() {
        List<String> changed = Arrays.asList("source-c", "source-a");
        assertEquals(0, VodSourceCursorPolicy.startIndex(changed, "source-b"));
    }

    @Test public void advancesToNextIdentityAndWrapsAfterLastBatch() {
        List<String> ids = Arrays.asList("source-a", "source-b", "source-c");
        assertEquals("source-c", VodSourceCursorPolicy.nextCursor(ids, 2));
        assertEquals("source-a", VodSourceCursorPolicy.nextCursor(ids, 3));
    }

    @Test public void spiderPoolUsesEndMarkerInsteadOfWrappingIntoDuplicateBatches() {
        java.util.ArrayList<String> ids = new java.util.ArrayList<>();
        for (int i = 0; i < 65; i++) ids.add("spider-" + i);
        int firstEnd = 32;
        assertEquals("spider-32", VodSourceCursorPolicy.nextCursorOrEnd(ids, firstEnd));
        int secondStart = VodSourceCursorPolicy.startIndex(ids,
                VodSourceCursorPolicy.nextCursorOrEnd(ids, firstEnd));
        int secondEnd = Math.min(ids.size(), secondStart + 32);
        assertEquals("spider-64", VodSourceCursorPolicy.nextCursorOrEnd(ids, secondEnd));
        int finalStart = VodSourceCursorPolicy.startIndex(ids,
                VodSourceCursorPolicy.nextCursorOrEnd(ids, secondEnd));
        assertEquals(64, finalStart);
        assertEquals(VodSourceCursorPolicy.END_CURSOR,
                VodSourceCursorPolicy.nextCursorOrEnd(ids, ids.size()));
        assertEquals(ids.size(), VodSourceCursorPolicy.startIndex(ids,
                VodSourceCursorPolicy.END_CURSOR));
    }

    @Test public void emptySpiderPoolIsMarkedComplete() {
        assertEquals(VodSourceCursorPolicy.END_CURSOR,
                VodSourceCursorPolicy.nextCursorOrEnd(null, 0));
    }

    @Test public void cooldownOnlyBatchCanAdvanceToLaterProviders() {
        assertTrue(VodSourceCursorPolicy.shouldAdvanceAfterBatch(false, false));
    }

    @Test public void failedOrSlowProvidersDoNotBlockLaterProviders() {
        assertTrue(VodSourceCursorPolicy.shouldAdvanceAfterBatch(true, false));
        assertTrue(VodSourceCursorPolicy.shouldAdvanceAfterBatch(false, true));
    }

    @Test public void pageCompletionWaitsForFailedOrUnfinishedRequests() {
        assertTrue(VodSourceCursorPolicy.isBatchComplete(false, false));
        assertFalse(VodSourceCursorPolicy.isBatchComplete(true, false));
        assertFalse(VodSourceCursorPolicy.isBatchComplete(false, true));
        assertFalse(VodSourceCursorPolicy.isBatchComplete(true, true));
    }

    @Test public void continuesInitialScanAfterFailureOrWhenMoreSourcesExist() {
        assertTrue(VodSourceCursorPolicy.shouldContinueAfterInitialBatch(false, false));
        assertTrue(VodSourceCursorPolicy.shouldContinueAfterInitialBatch(false, true));
        assertTrue(VodSourceCursorPolicy.shouldContinueAfterInitialBatch(true, true));
        assertFalse(VodSourceCursorPolicy.shouldContinueAfterInitialBatch(true, false));
    }

    @Test public void handlesEmptyAndInvalidInputs() {
        assertEquals(0, VodSourceCursorPolicy.startIndex(null, "source-a"));
        assertEquals(0, VodSourceCursorPolicy.startIndex(Arrays.asList("a"), ""));
        assertEquals("", VodSourceCursorPolicy.nextCursor(null, 1));
        assertEquals("", VodSourceCursorPolicy.nextCursor(Arrays.asList("a"), 2));
    }
    @Test public void advancesPageOnlyAfterFinalSourceBatchCompletes() {
        assertEquals(0, VodSourceCursorPolicy.completedPageAfterSourceCycle(0, false, true));
        assertEquals(0, VodSourceCursorPolicy.completedPageAfterSourceCycle(0, true, false));
        assertEquals(1, VodSourceCursorPolicy.completedPageAfterSourceCycle(0, true, true));
        assertEquals(2, VodSourceCursorPolicy.completedPageAfterSourceCycle(1, true, true));
        assertEquals(1, VodSourceCursorPolicy.completedPageAfterSourceCycle(1, false, true));
    }


}
