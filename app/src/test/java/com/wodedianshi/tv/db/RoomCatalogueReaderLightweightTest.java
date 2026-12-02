package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class RoomCatalogueReaderLightweightTest {
    @Test
    public void lightweightRecordKeepsRoomIdentityAndPrimaryRouteWithoutSourceHydration() {
        ChannelListRow row = new ChannelListRow(
                "room-row-1", "CCTV-1|https://primary.example/live.m3u8",
                "CCTV-1", "https://partition-primary.example/live.m3u8",
                "央视", "china", "cctv1", "中央电视台综合频道",
                "[\\"china\\",\\"geo:cities:cn-beijing\\"]", 3, 12);

        RoomCatalogueReader.LightweightChannelRecord record =
                new RoomCatalogueReader.LightweightChannelRecord(row);

        assertEquals("room-row-1", record.roomChannelId);
        assertEquals("https://primary.example/live.m3u8", record.url);
        assertEquals("央视", record.group);
        assertEquals("cctv1", record.tvgId);
        assertTrue(record.sourceScopes.contains("china"));
        assertTrue(record.sourceScopes.contains("geo:cities:cn-beijing"));
        assertTrue(record.requiresSourceHydration);
        assertEquals(3, record.persistedActiveSource);
    }

    @Test
    public void lightweightRecordDoesNotInventAPlayableRoute() {
        ChannelListRow row = new ChannelListRow(
                "room-row-2", "CCTV-2|", "CCTV-2", "",
                "央视", "china", "", "", "[]", 0, 13);
        RoomCatalogueReader.LightweightChannelRecord record =
                new RoomCatalogueReader.LightweightChannelRecord(row);

        assertEquals("", record.url);
        assertFalse(record.sourceScopes.contains("global"));
    }
}
