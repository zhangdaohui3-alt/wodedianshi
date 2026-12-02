package com.wodedianshi.tv.db;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;

public class LiveSourceHydrationPolicyTest {
    private RoomCatalogueReader.LightweightChannelRecord record(
            String id, String primary, int active) {
        return new RoomCatalogueReader.LightweightChannelRecord(new ChannelListRow(
                id, "CCTV-1|legacy", "CCTV-1", primary, "央视频道", "cat",
                "cctv1", "CCTV-1", "[]", active, 0));
    }

    private RoomCatalogueReader.HydratedChannelSources hydrated(
            String id, String active, boolean resolved, String... urls) {
        java.util.ArrayList<BackupSourceEntity> rows = new java.util.ArrayList<>();
        for (int i = 0; i < urls.length; i++) {
            rows.add(new BackupSourceEntity(id, urls[i], i, "[]"));
        }
        return new RoomCatalogueReader.HydratedChannelSources(
                rows, active, resolved, true);
    }

    @Test public void rankedRelationPrecedesPrimaryAndPersistedSelectionWins() {
        RoomCatalogueReader.LightweightChannelRecord row = record("row-1", "primary", 1);
        Map<String, RoomCatalogueReader.HydratedChannelSources> map = new LinkedHashMap<>();
        map.put("row-1", hydrated("row-1", "backup-b", true, "backup-a", "backup-b"));

        LiveSourceHydrationPolicy.Result result = LiveSourceHydrationPolicy.merge(
                Collections.singletonList(row), map, "primary");

        assertEquals(Arrays.asList("backup-a", "backup-b", "primary"), result.urls);
        assertEquals("backup-b", result.activeUrl);
    }

    @Test public void duplicateLogicalRowsKeepEveryRowsSourcesInMembershipOrder() {
        RoomCatalogueReader.LightweightChannelRecord first = record("row-1", "primary-1", 1);
        RoomCatalogueReader.LightweightChannelRecord second = record("row-2", "primary-2", 0);
        Map<String, RoomCatalogueReader.HydratedChannelSources> map = new LinkedHashMap<>();
        map.put("row-1", hydrated("row-1", "a2", true, "a1", "a2"));
        map.put("row-2", hydrated("row-2", "b1", true, "b1", "b2"));

        LiveSourceHydrationPolicy.Result result = LiveSourceHydrationPolicy.merge(
                Arrays.asList(first, second), map, "primary-1");

        assertEquals(Arrays.asList("a1", "a2", "b1", "b2", "primary-1", "primary-2"),
                result.urls);
        assertEquals("a2", result.activeUrl);
    }

    @Test public void emptyRelationsFallBackToPersistedPrimary() {
        RoomCatalogueReader.LightweightChannelRecord row = record("row-1", "primary", 0);
        Map<String, RoomCatalogueReader.HydratedChannelSources> map = new LinkedHashMap<>();
        map.put("row-1", hydrated("row-1", "primary", false));

        LiveSourceHydrationPolicy.Result result = LiveSourceHydrationPolicy.merge(
                Collections.singletonList(row), map, "legacy");

        assertEquals(Collections.singletonList("primary"), result.urls);
        assertEquals("primary", result.activeUrl);
    }

    @Test public void invalidPersistedSelectionUsesRequestedUrlOnlyWhenPresent() {
        RoomCatalogueReader.LightweightChannelRecord row = record("row-1", "primary", 99);
        Map<String, RoomCatalogueReader.HydratedChannelSources> map = new LinkedHashMap<>();
        map.put("row-1", hydrated("row-1", "untrusted", false, "line-a", "line-b"));

        LiveSourceHydrationPolicy.Result result = LiveSourceHydrationPolicy.merge(
                Collections.singletonList(row), map, "line-b");

        assertEquals("line-b", result.activeUrl);
    }

    @Test public void duplicateUrlsAcrossRoomRowsArePublishedOnce() {
        RoomCatalogueReader.LightweightChannelRecord first = record("row-1", "primary-1", 0);
        RoomCatalogueReader.LightweightChannelRecord second = record("row-2", "primary-2", 1);
        Map<String, RoomCatalogueReader.HydratedChannelSources> map = new LinkedHashMap<>();
        map.put("row-1", hydrated("row-1", "shared", true, "shared", "a-only"));
        map.put("row-2", hydrated("row-2", "b-only", true, "shared", "b-only"));

        LiveSourceHydrationPolicy.Result result = LiveSourceHydrationPolicy.merge(
                Arrays.asList(first, second), map, "primary-1");

        assertEquals(Arrays.asList("shared", "a-only", "b-only", "primary-1", "primary-2"),
                result.urls);
        assertEquals("shared", result.activeUrl);
    }

    @Test public void removingOneChannelsMappingsPreservesOtherOwners() {
        Object channelA = new Object();
        Object channelB = new Object();
        Map<String, Object> index = new LinkedHashMap<>();
        index.put("old-a", channelA);
        index.put("shared-b", channelB);
        index.put("old-a-2", channelA);

        LiveSourceHydrationPolicy.removeMappingsOwnedBy(index, channelA);

        assertFalse(index.containsKey("old-a"));
        assertFalse(index.containsKey("old-a-2"));
        assertSame(channelB, index.get("shared-b"));
    }

    @Test public void firstValidRoomMembershipSelectionWinsDeterministically() {
        RoomCatalogueReader.LightweightChannelRecord first = record("row-1", "primary-1", 0);
        RoomCatalogueReader.LightweightChannelRecord second = record("row-2", "primary-2", 0);
        Map<String, RoomCatalogueReader.HydratedChannelSources> map = new LinkedHashMap<>();
        map.put("row-1", hydrated("row-1", "first-active", true, "first-active", "first-backup"));
        map.put("row-2", hydrated("row-2", "second-active", true, "second-active", "second-backup"));

        LiveSourceHydrationPolicy.Result result = LiveSourceHydrationPolicy.merge(
                Arrays.asList(first, second), map, "second-active");

        // Room membership order is stable; the first valid persisted row is the
        // deterministic tie-breaker when duplicate logical rows disagree.
        assertEquals("first-active", result.activeUrl);
    }

}
