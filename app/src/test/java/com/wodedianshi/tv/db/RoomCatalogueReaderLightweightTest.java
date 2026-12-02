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
                "[\"china\",\"geo:cities:cn-beijing\"]", 3, 12);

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
    public void hydrationResolvesActiveUrlPerRoomRowAfterLogicalChannelMerge() {
        RoomCatalogueReader.LightweightChannelRecord first =
                new RoomCatalogueReader.LightweightChannelRecord(new ChannelListRow(
                        "room-a", "CCTV-1|https://legacy-a.example/live",
                        "CCTV-1", "https://ranked-a.example/live",
                        "央视", "china", "", "", "[]", 1, 1));
        RoomCatalogueReader.LightweightChannelRecord second =
                new RoomCatalogueReader.LightweightChannelRecord(new ChannelListRow(
                        "room-b", "CCTV-1|https://legacy-b.example/live",
                        "CCTV-1", "https://ranked-b.example/live",
                        "央视", "china", "", "", "[]", 0, 2));

        java.util.Map<String, java.util.List<BackupSourceEntity>> rows = new java.util.LinkedHashMap<>();
        rows.put("room-a", java.util.Arrays.asList(
                new BackupSourceEntity("room-a", "https://a1.example/live", 1, "[]"),
                new BackupSourceEntity("room-a", "https://a0.example/live", 0, "[]")));
        rows.put("room-b", java.util.Arrays.asList(
                new BackupSourceEntity("room-b", "https://b0.example/live", 0, "[]"),
                new BackupSourceEntity("room-b", "https://b1.example/live", 1, "[]")));

        java.util.Map<String, RoomCatalogueReader.HydratedChannelSources> hydrated =
                RoomCatalogueReader.resolveHydratedSources(java.util.Arrays.asList(first, second), rows);

        assertEquals("https://a1.example/live", hydrated.get("room-a").activeSourceUrl);
        assertEquals("https://b0.example/live", hydrated.get("room-b").activeSourceUrl);
        assertTrue(hydrated.get("room-a").persistedSelectionResolved);
        assertTrue(hydrated.get("room-b").persistedSelectionResolved);
    }

    @Test
    public void invalidSourceOrderDoesNotTrustPersistedActiveIndex() {
        RoomCatalogueReader.LightweightChannelRecord record =
                new RoomCatalogueReader.LightweightChannelRecord(new ChannelListRow(
                        "room-gap", "CCTV-2|https://legacy.example/live",
                        "CCTV-2", "https://safe-primary.example/live",
                        "央视", "china", "", "", "[]", 1, 3));
        java.util.Map<String, java.util.List<BackupSourceEntity>> rows =
                java.util.Collections.singletonMap("room-gap", java.util.Arrays.asList(
                        new BackupSourceEntity("room-gap", "https://source-2.example/live", 2, "[]"),
                        new BackupSourceEntity("room-gap", "https://source-0.example/live", 0, "[]")));

        RoomCatalogueReader.HydratedChannelSources hydrated =
                RoomCatalogueReader.resolveHydratedSources(
                        java.util.Collections.singletonList(record), rows).get("room-gap");

        assertEquals("https://safe-primary.example/live", hydrated.activeSourceUrl);
        assertFalse(hydrated.sourceOrderValid);
        assertFalse(hydrated.persistedSelectionResolved);
    }

    @Test
    public void missingSourceRowsUsePersistedRankedPrimaryAsFallback() {
        RoomCatalogueReader.LightweightChannelRecord record =
                new RoomCatalogueReader.LightweightChannelRecord(new ChannelListRow(
                        "room-empty", "CCTV-3|https://legacy.example/live",
                        "CCTV-3", "https://ranked-primary.example/live",
                        "央视", "china", "", "", "[]", 0, 4));

        RoomCatalogueReader.HydratedChannelSources hydrated =
                RoomCatalogueReader.resolveHydratedSources(
                        java.util.Collections.singletonList(record),
                        java.util.Collections.emptyMap()).get("room-empty");

        assertEquals("https://ranked-primary.example/live", hydrated.activeSourceUrl);
        assertTrue(hydrated.sources.isEmpty());
        assertFalse(hydrated.persistedSelectionResolved);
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

    @Test
    public void duplicatePrioritiesDoNotResolvePersistedActiveIndex() {
        RoomCatalogueReader.LightweightChannelRecord record =
                new RoomCatalogueReader.LightweightChannelRecord(new ChannelListRow(
                        "room-duplicate-priority", "CCTV-4|https://legacy.example/live",
                        "CCTV-4", "https://safe-primary.example/live",
                        "央视", "china", "", "", "[]", 1, 4));
        java.util.Map<String, java.util.List<BackupSourceEntity>> rows =
                java.util.Collections.singletonMap("room-duplicate-priority", java.util.Arrays.asList(
                        new BackupSourceEntity("room-duplicate-priority", "https://source-a.example/live", 0, "[]"),
                        new BackupSourceEntity("room-duplicate-priority", "https://source-b.example/live", 0, "[]")));

        RoomCatalogueReader.HydratedChannelSources hydrated =
                RoomCatalogueReader.resolveHydratedSources(
                        java.util.Collections.singletonList(record), rows).get("room-duplicate-priority");

        assertEquals("https://safe-primary.example/live", hydrated.activeSourceUrl);
        assertFalse(hydrated.sourceOrderValid);
        assertFalse(hydrated.persistedSelectionResolved);
    }

    @Test
    public void hydrationFiltersBlankAndForeignRowsWithoutChangingTheValidOrder() {
        RoomCatalogueReader.LightweightChannelRecord record =
                new RoomCatalogueReader.LightweightChannelRecord(new ChannelListRow(
                        "room-filter", "CCTV-5|https://legacy.example/live",
                        "CCTV-5", "https://safe-primary.example/live",
                        "央视", "china", "", "", "[]", 1, 5));
        java.util.Map<String, java.util.List<BackupSourceEntity>> rows =
                java.util.Collections.singletonMap("room-filter", java.util.Arrays.asList(
                        null,
                        new BackupSourceEntity("another-room", "https://foreign.example/live", 0, "[]"),
                        new BackupSourceEntity("room-filter", " ", 0, "[]"),
                        new BackupSourceEntity("room-filter", "https://source-a.example/live", 0, "[]"),
                        new BackupSourceEntity("room-filter", "https://source-b.example/live", 1, "[]")));

        RoomCatalogueReader.HydratedChannelSources hydrated =
                RoomCatalogueReader.resolveHydratedSources(
                        java.util.Collections.singletonList(record), rows).get("room-filter");

        assertEquals(2, hydrated.sources.size());
        assertEquals("https://source-b.example/live", hydrated.activeSourceUrl);
        assertTrue(hydrated.sourceOrderValid);
        assertTrue(hydrated.persistedSelectionResolved);
    }

}
