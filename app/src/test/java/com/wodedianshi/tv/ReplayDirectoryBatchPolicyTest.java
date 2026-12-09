package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class ReplayDirectoryBatchPolicyTest {
    @Test public void emptyAndOutOfRangeWindowsDoNotAdvance() {
        assertEquals(0, ReplayDirectoryBatchPolicy.endIndex(0, 0));
        assertEquals(-1, ReplayDirectoryBatchPolicy.endIndex(10, -1));
        assertEquals(10, ReplayDirectoryBatchPolicy.endIndex(10, 10));
    }

    @Test public void capsEachRoomQueryAtSixtyFourIds() {
        assertEquals(64, ReplayDirectoryBatchPolicy.endIndex(64, 0));
        assertEquals(64, ReplayDirectoryBatchPolicy.endIndex(65, 0));
        assertEquals(128, ReplayDirectoryBatchPolicy.endIndex(129, 64));
    }

    @Test public void preservesShortFinalBatch() {
        assertEquals(70, ReplayDirectoryBatchPolicy.endIndex(70, 64));
        assertEquals(129, ReplayDirectoryBatchPolicy.endIndex(129, 128));
    }
}
