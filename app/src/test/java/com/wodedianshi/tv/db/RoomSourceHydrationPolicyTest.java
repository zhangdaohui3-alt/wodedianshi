package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class RoomSourceHydrationPolicyTest {
    @Test
    public void batchesAreBoundedAndPreserveStableUniqueOrder() {
        ArrayList<String> ids = new ArrayList<>();
        for (int i = 0; i < 130; i++) ids.add("room-" + i);
        ids.add(4, "room-2");
        ids.add(null);
        ids.add("");

        List<List<String>> batches = RoomSourceHydrationPolicy.batches(ids);

        assertEquals(3, batches.size());
        assertEquals(64, batches.get(0).size());
        assertEquals(64, batches.get(1).size());
        assertEquals(2, batches.get(2).size());
        assertEquals("room-0", batches.get(0).get(0));
        assertEquals("room-64", batches.get(1).get(0));
        assertEquals("room-129", batches.get(2).get(1));
    }

    @Test
    public void emptyMembershipDoesNotIssueAnEmptyQueryBatch() {
        assertTrue(RoomSourceHydrationPolicy.batches(null).isEmpty());
        assertTrue(RoomSourceHydrationPolicy.batches(Arrays.asList(null, "")).isEmpty());
    }

    @Test
    public void staleOrInvalidCatalogueVersionsAreRejected() {
        assertTrue(RoomSourceHydrationPolicy.isCurrent(17L, 17L));
        assertFalse(RoomSourceHydrationPolicy.isCurrent(17L, 18L));
        assertFalse(RoomSourceHydrationPolicy.isCurrent(0L, 0L));
        assertFalse(RoomSourceHydrationPolicy.isCurrent(-1L, -1L));
    }
}
