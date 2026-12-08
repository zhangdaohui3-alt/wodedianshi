package com.wodedianshi.tv.db;

import com.wodedianshi.domain.epg.XmlTvChannelMappingPolicy;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import static org.junit.Assert.*;

public class RoomCatalogueEpgMappingTest {
    private static final String CHINA_SCOPE = "[\"china\"]";
    private static final String GLOBAL_SCOPE = "[\"global\"]";

    private RoomCatalogueReader.ChannelRecord channel(String id, String name,
            String channelTvgId, BackupSourceEntity... sources) {
        ChannelEntity entity = new ChannelEntity(id, name + "|https://live.invalid/" + id,
                name, "https://live.invalid/" + id, "央视", "cat",
                channelTvgId, "", CHINA_SCOPE, 0, 0);
        return new RoomCatalogueReader.ChannelRecord(entity, Arrays.asList(sources));
    }

    private RoomCatalogueReader.Snapshot snapshot(RoomCatalogueReader.ChannelRecord... channels) {
        return new RoomCatalogueReader.Snapshot(new ArrayList<>(Arrays.asList(channels)),
                new java.util.HashSet<>(), channels.length, 1L);
    }

    @Test public void exactPerSourceTvgIdResolvesToItsOwningCanonicalChannel() {
        RoomCatalogueReader.ChannelRecord channel = channel("canonical-cctv1", "CCTV-1", "",
                new BackupSourceEntity("canonical-cctv1", "https://feed-a.invalid/cctv1",
                        0, CHINA_SCOPE, "", "", "", "feed-a", "provider-cctv1", "央视综合"));
        assertTrue(channel.backupSourceScopes.containsKey("https://feed-a.invalid/cctv1"));
        assertTrue(channel.backupSourceScopes.get("https://feed-a.invalid/cctv1").contains("china"));
        assertTrue(channel.backupSourceReplay.containsKey("https://feed-a.invalid/cctv1"));
        assertEquals("provider-cctv1", channel.backupSourceReplay.get(
                "https://feed-a.invalid/cctv1").tvgId);
        assertEquals(2, RoomCatalogueEpgMapping.mappings(snapshot(channel)).size());
        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(channel), "provider-cctv1");
        assertEquals(XmlTvChannelMappingPolicy.Status.MATCHED, result.status);
        assertEquals("canonical-cctv1", result.canonicalChannelIdentity);
    }

    @Test public void channelLevelTvgIdRequiresChinaScopedPrimaryUrlOwnership() {
        RoomCatalogueReader.ChannelRecord channel = channel("canonical-cctv2", "CCTV-2",
                "provider-cctv2", new BackupSourceEntity("canonical-cctv2",
                "https://live.invalid/canonical-cctv2", 0, CHINA_SCOPE,
                "", "", "", "feed-cctv2", "provider-cctv2", "CCTV-2"));
        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(channel), "provider-cctv2");
        assertEquals(XmlTvChannelMappingPolicy.Status.MATCHED, result.status);
        assertEquals("canonical-cctv2", result.canonicalChannelIdentity);
    }

    @Test public void providerIdOwnedByTwoCanonicalChannelsIsRejectedAsAmbiguous() {
        RoomCatalogueReader.ChannelRecord first = channel("canonical-a", "频道甲", "",
                new BackupSourceEntity("canonical-a", "https://feed-a.invalid/a",
                        0, CHINA_SCOPE, "", "", "", "feed-a", "provider-shared", "频道甲"));
        RoomCatalogueReader.ChannelRecord second = channel("canonical-b", "频道乙", "",
                new BackupSourceEntity("canonical-b", "https://feed-b.invalid/b",
                        0, CHINA_SCOPE, "", "", "", "feed-b", "provider-shared", "频道乙"));
        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(first, second), "provider-shared");
        assertEquals(XmlTvChannelMappingPolicy.Status.AMBIGUOUS, result.status);
        assertNull(result.canonicalChannelIdentity);
    }

    @Test public void parsedProgrammesAttachOnlyThroughExactRoomIds() throws Exception {
        RoomCatalogueReader.ChannelRecord matched = channel("canonical-cctv1", "CCTV-1", "",
                new BackupSourceEntity("canonical-cctv1", "https://feed-a.invalid/cctv1",
                        0, CHINA_SCOPE, "", "", "", "feed-a", "provider-cctv1", "央视综合"));
        RoomCatalogueReader.ChannelRecord conflictA = channel("canonical-a", "频道甲", "",
                new BackupSourceEntity("canonical-a", "https://feed-a.invalid/a",
                        0, CHINA_SCOPE, "", "", "", "feed-a", "provider-shared", "频道甲"));
        RoomCatalogueReader.ChannelRecord conflictB = channel("canonical-b", "频道乙", "",
                new BackupSourceEntity("canonical-b", "https://feed-b.invalid/b",
                        0, CHINA_SCOPE, "", "", "", "feed-b", "provider-shared", "频道乙"));
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<tv>"
                + "<programme channel=\"provider-cctv1\" start=\"20261207080000 +0000\" stop=\"20261207090000 +0000\">"
                + "<title lang=\"zh\">新闻联播</title></programme>"
                + "<programme channel=\"provider-shared\" start=\"20261207090000 +0000\" stop=\"20261207100000 +0000\">"
                + "<title>冲突节目</title></programme>"
                + "<programme channel=\"CCTV-1\" start=\"20261207100000 +0000\" stop=\"20261207110000 +0000\">"
                + "<title>不得按名称猜测</title></programme>"
                + "</tv>";
        java.util.List<com.wodedianshi.domain.epg.XmlTvProgrammeParser.Programme> parsed =
                com.wodedianshi.domain.epg.XmlTvProgrammeParser.parse(
                        new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        100);
        RoomCatalogueEpgMapping.MappingBatch batch = RoomCatalogueEpgMapping.mapProgrammes(
                snapshot(matched, conflictA, conflictB), parsed);
        assertEquals(1, batch.matched.size());
        assertEquals("canonical-cctv1", batch.matched.get(0).canonicalChannelId);
        assertEquals("新闻联播", batch.matched.get(0).title);
        assertEquals(1, batch.ambiguousCount);
        assertEquals(1, batch.unmappedCount);
    }

    @Test public void globalScopeSourcesAreExcludedFromChinaReplay() {
        ChannelEntity globalEntity = new ChannelEntity("global-cctv", "央视|https://live.invalid/global",
                "央视", "https://live.invalid/global", "Global", "cat",
                "provider-global", "", GLOBAL_SCOPE, 0, 0);
        RoomCatalogueReader.ChannelRecord global = new RoomCatalogueReader.ChannelRecord(
                globalEntity, Arrays.asList(new BackupSourceEntity("global-cctv",
                "https://feed.invalid/global", 0, GLOBAL_SCOPE, "", "", "",
                "global-feed", "provider-global-backup", "CCTV")));
        assertEquals(XmlTvChannelMappingPolicy.Status.UNMAPPED,
                RoomCatalogueEpgMapping.resolve(snapshot(global), "provider-global").status);
        assertEquals(XmlTvChannelMappingPolicy.Status.UNMAPPED,
                RoomCatalogueEpgMapping.resolve(snapshot(global), "provider-global-backup").status);
    }


    @Test public void explicitTvgIdAliasesMatchXmltvPunctuationAndCase() throws Exception {
        RoomCatalogueReader.ChannelRecord channel = channel("canonical-cctv1", "CCTV-1", "",
                new BackupSourceEntity("canonical-cctv1", "https://feed-a.invalid/cctv1",
                        0, CHINA_SCOPE, "", "", "", "feed-a", "CCTV-1", "央视综合"));
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<tv><programme channel=\"cctv1\" start=\"20261207080000 +0000\" stop=\"20261207090000 +0000\">"
                + "<title>新闻联播</title></programme></tv>";
        java.util.List<com.wodedianshi.domain.epg.XmlTvProgrammeParser.Programme> parsed =
                com.wodedianshi.domain.epg.XmlTvProgrammeParser.parse(
                        new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        100);
        RoomCatalogueEpgMapping.MappingBatch batch = RoomCatalogueEpgMapping.mapProgrammes(
                snapshot(channel), parsed);
        assertEquals(1, batch.matched.size());
        assertEquals("canonical-cctv1", batch.matched.get(0).canonicalChannelId);
    }

    @Test public void displayNameNeverActsAsAnEpgIdentityFallback() {
        XmlTvChannelMappingPolicy.Resolution result = RoomCatalogueEpgMapping.resolve(
                snapshot(channel("canonical-cctv1", "CCTV-1", "")), "CCTV-1");
        assertEquals(XmlTvChannelMappingPolicy.Status.UNMAPPED, result.status);
        assertNull(result.canonicalChannelIdentity);
    }
}
