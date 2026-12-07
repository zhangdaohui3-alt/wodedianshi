package com.wodedianshi.tv.db;

import com.wodedianshi.domain.epg.XmlTvChannelMappingPolicy;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import static org.junit.Assert.*;

public class RoomCatalogueEpgMappingTest {
    private RoomCatalogueReader.ChannelRecord channel(String id, String name,
            String channelTvgId, BackupSourceEntity... sources) {
        ChannelEntity entity = new ChannelEntity(id, name + "|https://live.invalid/" + id,
                name, "https://live.invalid/" + id, "央视", "cat",
                channelTvgId, "", "[]", 0, 0);
        return new RoomCatalogueReader.ChannelRecord(entity, Arrays.asList(sources));
    }

    private RoomCatalogueReader.Snapshot snapshot(RoomCatalogueReader.ChannelRecord... channels) {
        return new RoomCatalogueReader.Snapshot(new ArrayList<>(Arrays.asList(channels)),
                new java.util.HashSet<>(), channels.length, 1L);
    }

    @Test public void exactPerSourceTvgIdResolvesToItsOwningCanonicalChannel() {
        RoomCatalogueReader.ChannelRecord channel = channel("canonical-cctv1", "CCTV-1", "",
                new BackupSourceEntity("canonical-cctv1", "https://feed-a.invalid/cctv1",
                        0, "[]", "", "", "", "feed-a", "provider-cctv1", "央视综合"));
        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(channel), "provider-cctv1");

        assertEquals(XmlTvChannelMappingPolicy.Status.MATCHED, result.status);
        assertEquals("canonical-cctv1", result.canonicalChannelIdentity);
    }

    @Test public void channelLevelTvgIdIsAlsoAnExplicitExactMapping() {
        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(channel("canonical-cctv2", "CCTV-2", "provider-cctv2")),
                "provider-cctv2");

        assertEquals(XmlTvChannelMappingPolicy.Status.MATCHED, result.status);
        assertEquals("canonical-cctv2", result.canonicalChannelIdentity);
    }

    @Test public void providerIdOwnedByTwoCanonicalChannelsIsRejectedAsAmbiguous() {
        RoomCatalogueReader.ChannelRecord first = channel("canonical-a", "频道甲", "",
                new BackupSourceEntity("canonical-a", "https://feed-a.invalid/a",
                        0, "[]", "", "", "", "feed-a", "provider-shared", "频道甲"));
        RoomCatalogueReader.ChannelRecord second = channel("canonical-b", "频道乙", "",
                new BackupSourceEntity("canonical-b", "https://feed-b.invalid/b",
                        0, "[]", "", "", "", "feed-b", "provider-shared", "频道乙"));

        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(first, second), "provider-shared");

        assertEquals(XmlTvChannelMappingPolicy.Status.AMBIGUOUS, result.status);
        assertNull(result.canonicalChannelIdentity);
    }

    @Test public void displayNameNeverActsAsAnEpgIdentityFallback() {
        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(channel("canonical-cctv1", "CCTV-1", "")), "CCTV-1");

        assertEquals(XmlTvChannelMappingPolicy.Status.UNMAPPED, result.status);
        assertNull(result.canonicalChannelIdentity);
    }
}
