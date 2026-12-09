package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayEpgWindowPolicyTest {
    private static final long HOUR=60L*60L*1000L;

    @Test public void widensRawEpgLookupForMaximumProviderCorrections() {
        long start=1700000000000L,end=1700003600000L;
        assertEquals(start-14L*HOUR,ReplayEpgWindowPolicy.queryStart(start));
        assertEquals(end+12L*HOUR,ReplayEpgWindowPolicy.queryEnd(end));
    }

    @Test public void saturatesAtLongBoundariesWithoutWrapping() {
        assertEquals(0L,ReplayEpgWindowPolicy.queryStart(Long.MIN_VALUE+1L));
        assertEquals(Long.MAX_VALUE,ReplayEpgWindowPolicy.queryEnd(Long.MAX_VALUE-1L));
    }
}
