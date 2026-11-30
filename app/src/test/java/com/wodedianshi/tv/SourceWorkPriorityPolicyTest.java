package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceWorkPriorityPolicyTest {
    @Test public void explicitChannelRefreshRequestsAndReleasesPriority() {
        SourceWorkPriorityPolicy.clearSingleChannelRefresh();
        assertFalse(SourceWorkPriorityPolicy.shouldYieldBackgroundWork());

        SourceWorkPriorityPolicy.requestSingleChannelRefresh();
        assertTrue(SourceWorkPriorityPolicy.shouldYieldBackgroundWork());

        SourceWorkPriorityPolicy.clearSingleChannelRefresh();
        assertFalse(SourceWorkPriorityPolicy.shouldYieldBackgroundWork());
    }

    @Test public void repeatedRequestsRemainOneCoalescedPrioritySignal() {
        SourceWorkPriorityPolicy.clearSingleChannelRefresh();
        SourceWorkPriorityPolicy.requestSingleChannelRefresh();
        SourceWorkPriorityPolicy.requestSingleChannelRefresh();
        assertTrue(SourceWorkPriorityPolicy.shouldYieldBackgroundWork());
        SourceWorkPriorityPolicy.clearSingleChannelRefresh();
        assertFalse(SourceWorkPriorityPolicy.shouldYieldBackgroundWork());
    }
}
