package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceQoeMetricPolicyTest {
    @Test public void counterIncrementIsMonotonicAndSaturating() {
        assertEquals(1, SourceQoeMetricPolicy.increment(0));
        assertEquals(1, SourceQoeMetricPolicy.increment(-8));
        assertEquals(Integer.MAX_VALUE, SourceQoeMetricPolicy.increment(Integer.MAX_VALUE));
    }

    @Test public void runningAverageUsesSampleCountWithoutMultiplicationOverflow() {
        assertEquals(100L, SourceQoeMetricPolicy.updatedAverage(0L, 0, 100L));
        assertEquals(150L, SourceQoeMetricPolicy.updatedAverage(100L, 1, 200L));
        assertEquals(100L, SourceQoeMetricPolicy.updatedAverage(200L, 1, 0L));
    }

    @Test public void runningAverageHandlesExtremeLongValues() {
        assertEquals(Long.MAX_VALUE, SourceQoeMetricPolicy.updatedAverage(
                Long.MAX_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE / 2L + 1L,
                SourceQoeMetricPolicy.updatedAverage(Long.MAX_VALUE, 1, 0L));
    }

    @Test public void negativePersistedValuesAreTreatedAsEmptyHistory() {
        assertEquals(1, SourceQoeMetricPolicy.increment(-1));
        assertEquals(50L, SourceQoeMetricPolicy.updatedAverage(-10L, -4, 50L));
    }
}
