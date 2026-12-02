package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class RoomChannelMembershipTest {
    @Test
    public void preservesEveryDistinctRoomRowWhenDuplicateChannelsMerge() {
        RoomChannelMembership kept = new RoomChannelMembership();
        kept.add("room-cctv-primary");
        kept.add("room-cctv-backup");

        RoomChannelMembership duplicate = new RoomChannelMembership();
        duplicate.add("room-other-feed");
        duplicate.add("room-cctv-primary");

        kept.addAll(duplicate.snapshot());

        assertEquals(3, kept.size());
        assertEquals(Arrays.asList(
                "room-cctv-primary", "room-cctv-backup", "room-other-feed"),
                kept.snapshot());
    }

    @Test
    public void ignoresNullAndEmptyIdsWithoutCreatingPhantomMembership() {
        RoomChannelMembership membership = new RoomChannelMembership();
        membership.add(null);
        membership.add("");
        membership.add("room-1");
        membership.add("room-1");

        assertEquals(1, membership.size());
        assertTrue(membership.snapshot().contains("room-1"));
    }
}
