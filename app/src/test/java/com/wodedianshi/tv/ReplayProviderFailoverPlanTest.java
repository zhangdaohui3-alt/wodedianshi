package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;

public class ReplayProviderFailoverPlanTest {
    private ReplayProviderFailoverPlan.Candidate c(String id, int priority, boolean enabled, long cooldown) {
        return new ReplayProviderFailoverPlan.Candidate(id, priority, enabled, cooldown);
    }
    @Test public void sortsByPriorityAndPreservesTieOrder() {
        ReplayProviderFailoverPlan.Plan p = ReplayProviderFailoverPlan.create(Arrays.asList(
                c("third", 2, true, 0), c("first", 1, true, 0), c("second", 1, true, 0)),
                100L, null, 8);
        assertEquals(Arrays.asList("first", "second", "third"), p.providerIds);
    }
    @Test public void excludesDisabledCoolingAndAlreadyAttempted() {
        ReplayProviderFailoverPlan.Plan p = ReplayProviderFailoverPlan.create(Arrays.asList(
                c("off", 0, false, 0), c("cool", 1, true, 101), c("tried", 2, true, 0),
                c("ready", 3, true, 0)), 100L, Collections.singleton("tried"), 8);
        assertEquals(Collections.singletonList("ready"), p.providerIds);
        assertEquals(1, p.skippedDisabled);
        assertEquals(1, p.skippedCoolingDown);
    }
    @Test public void deduplicatesProviderIds() {
        ReplayProviderFailoverPlan.Plan p = ReplayProviderFailoverPlan.create(Arrays.asList(
                c("same", 2, true, 0), c("same", 1, true, 0)), 100L, null, 8);
        assertEquals(Collections.singletonList("same"), p.providerIds);
        assertEquals(1, p.skippedDuplicate);
    }
    @Test public void enforcesFiniteAttemptLimit() {
        List<ReplayProviderFailoverPlan.Candidate> candidates = new ArrayList<ReplayProviderFailoverPlan.Candidate>();
        for (int i = 0; i < 10; i++) candidates.add(c("p" + i, i, true, 0));
        ReplayProviderFailoverPlan.Plan p = ReplayProviderFailoverPlan.create(candidates, 100L, null, 999);
        assertEquals(ReplayProviderFailoverPlan.MAX_ATTEMPTS, p.providerIds.size());
    }
    @Test public void returnsEmptyWhenEveryProviderIsExcluded() {
        ReplayProviderFailoverPlan.Plan p = ReplayProviderFailoverPlan.create(Arrays.asList(
                c("a", 0, true, 0)), 100L, new HashSet<String>(Collections.singleton("a")), 3);
        assertTrue(p.isEmpty());
    }
    @Test public void defaultsInvalidLimitAndIgnoresInvalidCandidates() {
        ReplayProviderFailoverPlan.Plan p = ReplayProviderFailoverPlan.create(Arrays.asList(
                null, c(" ", 0, true, 0), c("valid", 0, true, 0)), 100L, null, 0);
        assertEquals(Collections.singletonList("valid"), p.providerIds);
        assertEquals(2, p.skippedInvalid);
    }
}
