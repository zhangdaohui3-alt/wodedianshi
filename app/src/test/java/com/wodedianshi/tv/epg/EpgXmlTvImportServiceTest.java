package com.wodedianshi.tv.epg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.room.Room;
import com.wodedianshi.tv.db.AppDatabase;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class EpgXmlTvImportServiceTest {
    private AppDatabase database;
    private EpgXmlTvImportService service;

    @Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
        service = new EpgXmlTvImportService(new XmlTvIngestionParser(),
                new EpgProgrammeStore(database.epgProgrammeDao()));
        database.epgSourceDao().upsert(new com.wodedianshi.tv.db.EpgSourceEntity(
                "configured-a", "Configured A", "XMLTV_URL", "https://a.example/epg.xml",
                "Asia/Shanghai", true, 0, 60, 0L, 0L, "", 1_800_000_000_000L,
                1_800_000_000_000L));
    }

    @After public void tearDown() {
        if (database != null) database.close();
    }

    @Test public void discoversMapsAndPersistsOnlyUnambiguousChannelProgrammes() throws Exception {
        final byte[] xml = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<tv>"
                + "<channel id=\"cctv-one\"><display-name>中央电视台综合频道</display-name></channel>"
                + "<channel id=\"local-unknown\"><display-name>未知频道</display-name></channel>"
                + "<programme channel=\"cctv-one\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>新闻联播</title><desc>晚间新闻</desc></programme>"
                + "<programme channel=\"local-unknown\" start=\"20261201190000 +0800\" stop=\"20261201200000 +0800\">"
                + "<title>未知节目</title></programme>"
                + "</tv>").getBytes(StandardCharsets.UTF_8);

        EpgChannelMappingPolicy.ChannelDefinition cctv = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv1", Collections.<String>emptyList(),
                Arrays.asList("CCTV-1", "中央电视台综合频道"));
        EpgXmlTvImportService.ImportReport report = service.importFeed(
                () -> new ByteArrayInputStream(xml), Collections.singletonList(cctv),
                Collections.<String, String>emptyMap(), 1_800_000_000_000L);

        assertEquals(1, report.importedProgrammeCount);
        assertEquals(1, report.unmappedProgrammeCount);
        assertEquals("cctv1", report.acceptedMappings.get("cctv-one"));
        assertTrue(report.unmappedXmltvIds.contains("local-unknown"));
        assertEquals(1, database.epgProgrammeDao().getProgrammeWindow(
                "cctv1", 1L, Long.MAX_VALUE).size());
    }

    @Test public void configuredImportReplacesOnlyItsOwnCompleteSnapshot() throws Exception {
        EpgChannelMappingPolicy.ChannelDefinition cctv = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv1", Collections.<String>emptyList(),
                Arrays.asList("CCTV-1", "中央电视台综合频道"));
        byte[] first = ("<tv><channel id=\"cctv-one\"><display-name>CCTV-1</display-name></channel>"
                + "<programme channel=\"cctv-one\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>节目A</title></programme></tv>").getBytes(StandardCharsets.UTF_8);
        byte[] second = ("<tv><channel id=\"cctv-one\"><display-name>CCTV-1</display-name></channel>"
                + "<programme channel=\"cctv-one\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>节目B</title></programme></tv>").getBytes(StandardCharsets.UTF_8);

        service.importFeed("configured-a", () -> new ByteArrayInputStream(first),
                Collections.singletonList(cctv), Collections.<String, String>emptyMap(),
                1_800_000_000_000L);
        assertEquals(1, database.epgProgrammeDao().countSourceContributions("configured-a"));

        service.importFeed("configured-a", () -> new ByteArrayInputStream(second),
                Collections.singletonList(cctv), Collections.<String, String>emptyMap(),
                1_800_000_000_001L);
        java.util.List<com.wodedianshi.tv.db.EpgProgrammeEntity> rows =
                database.epgProgrammeDao().getProgrammeWindow("cctv1", 1L, Long.MAX_VALUE);
        assertEquals(1, rows.size());
        assertEquals("节目B", rows.get(0).title);

        try {
            service.importFeed("configured-a",
                    () -> new ByteArrayInputStream("<tv><programme".getBytes(StandardCharsets.UTF_8)),
                    Collections.singletonList(cctv), Collections.<String, String>emptyMap(),
                    1_800_000_000_002L);
            throw new AssertionError("malformed refresh must fail");
        } catch (org.xml.sax.SAXException expected) {
            // A failed parse must not replace the last complete source snapshot.
        }
        rows = database.epgProgrammeDao().getProgrammeWindow("cctv1", 1L, Long.MAX_VALUE);
        assertEquals(1, rows.size());
        assertEquals("节目B", rows.get(0).title);
        assertEquals(1, database.epgProgrammeDao().countSourceContributions("configured-a"));
    }

    @Test public void manualOverrideWinsOverAmbiguousAlias() throws Exception {
        final byte[] xml = ("<tv><channel id=\"same\"><display-name>新闻频道</display-name></channel>"
                + "<programme channel=\"same\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>新闻</title></programme></tv>").getBytes(StandardCharsets.UTF_8);
        EpgChannelMappingPolicy.ChannelDefinition a = new EpgChannelMappingPolicy.ChannelDefinition(
                "channel-a", Collections.<String>emptyList(), Collections.singletonList("新闻频道"));
        EpgChannelMappingPolicy.ChannelDefinition b = new EpgChannelMappingPolicy.ChannelDefinition(
                "channel-b", Collections.<String>emptyList(), Collections.singletonList("新闻频道"));
        EpgXmlTvImportService.ImportReport report = service.importFeed(
                () -> new ByteArrayInputStream(xml), Arrays.asList(a, b),
                Collections.singletonMap("same", "channel-b"), 1_800_000_000_000L);
        assertEquals("channel-b", report.acceptedMappings.get("same"));
        assertTrue(report.ambiguousXmltvIds.isEmpty());
        assertEquals(1, report.importedProgrammeCount);
    }

    @Test public void validEmptyFeedWithdrawsOnlyItsOwnPreviousSnapshot() throws Exception {
        EpgChannelMappingPolicy.ChannelDefinition cctv = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv1", Collections.<String>emptyList(),
                Arrays.asList("CCTV-1", "中央电视台综合频道"));
        byte[] populated = ("<tv><channel id=\"cctv-one\"><display-name>CCTV-1</display-name></channel>"
                + "<programme channel=\"cctv-one\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>旧节目</title></programme></tv>").getBytes(StandardCharsets.UTF_8);
        byte[] empty = "<tv></tv>".getBytes(StandardCharsets.UTF_8);

        service.importFeed("configured-a", () -> new ByteArrayInputStream(populated),
                Collections.singletonList(cctv), Collections.<String, String>emptyMap(),
                1_800_000_000_000L);
        assertEquals(1, database.epgProgrammeDao().countSourceContributions("configured-a"));

        EpgXmlTvImportService.ImportReport report = service.importFeed("configured-a",
                () -> new ByteArrayInputStream(empty), Collections.singletonList(cctv),
                Collections.<String, String>emptyMap(), 1_800_000_000_001L);
        assertEquals(0, report.importedProgrammeCount);
        assertEquals(0, database.epgProgrammeDao().countSourceContributions("configured-a"));
        assertEquals(0, database.epgProgrammeDao().getProgrammeWindow(
                "cctv1", 1L, Long.MAX_VALUE).size());
    }

    @Test public void whollyUnmappedFeedDoesNotWithdrawPreviousSnapshot() throws Exception {
        EpgChannelMappingPolicy.ChannelDefinition cctv = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv1", Collections.<String>emptyList(),
                Arrays.asList("CCTV-1", "中央电视台综合频道"));
        byte[] populated = ("<tv><channel id=\"cctv-one\"><display-name>CCTV-1</display-name></channel>"
                + "<programme channel=\"cctv-one\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>旧节目</title></programme></tv>").getBytes(StandardCharsets.UTF_8);
        byte[] unmapped = ("<tv><channel id=\"unknown\"><display-name>未知频道</display-name></channel>"
                + "<programme channel=\"unknown\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>未映射节目</title></programme></tv>").getBytes(StandardCharsets.UTF_8);

        service.importFeed("configured-a", () -> new ByteArrayInputStream(populated),
                Collections.singletonList(cctv), Collections.<String, String>emptyMap(),
                1_800_000_000_000L);
        EpgXmlTvImportService.ImportReport report = service.importFeed("configured-a",
                () -> new ByteArrayInputStream(unmapped), Collections.singletonList(cctv),
                Collections.<String, String>emptyMap(), 1_800_000_000_001L);

        assertEquals(0, report.importedProgrammeCount);
        assertEquals(1, report.unmappedProgrammeCount);
        assertEquals(1, database.epgProgrammeDao().countSourceContributions("configured-a"));
        java.util.List<com.wodedianshi.tv.db.EpgProgrammeEntity> rows =
                database.epgProgrammeDao().getProgrammeWindow("cctv1", 1L, Long.MAX_VALUE);
        assertEquals(1, rows.size());
        assertEquals("旧节目", rows.get(0).title);
    }

    @Test public void partiallyUnmappedFeedDoesNotReplaceCompleteSnapshot() throws Exception {
        EpgChannelMappingPolicy.ChannelDefinition cctv = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv1", Collections.<String>emptyList(),
                Arrays.asList("CCTV-1", "中央电视台综合频道"));
        byte[] populated = ("<tv><channel id=\"cctv-one\"><display-name>CCTV-1</display-name></channel>"
                + "<programme channel=\"cctv-one\" start=\"20261201190000\" stop=\"20261201200000\">"
                + "<title>完整快照旧节目</title></programme></tv>").getBytes(StandardCharsets.UTF_8);
        byte[] partial = ("<tv><channel id=\"cctv-one\"><display-name>CCTV-1</display-name></channel>"
                + "<channel id=\"unknown\"><display-name>未知频道</display-name></channel>"
                + "<programme channel=\"cctv-one\" start=\"20261201200000\" stop=\"20261201210000\">"
                + "<title>部分新节目</title></programme>"
                + "<programme channel=\"unknown\" start=\"20261201210000\" stop=\"20261201220000\">"
                + "<title>未映射节目</title></programme></tv>").getBytes(StandardCharsets.UTF_8);

        service.importFeed("configured-a", () -> new ByteArrayInputStream(populated),
                Collections.singletonList(cctv), Collections.<String, String>emptyMap(),
                1_800_000_000_000L);
        EpgXmlTvImportService.ImportReport report = service.importFeed("configured-a",
                () -> new ByteArrayInputStream(partial), Collections.singletonList(cctv),
                Collections.<String, String>emptyMap(), 1_800_000_000_001L);

        assertEquals(0, report.importedProgrammeCount);
        assertEquals(1, report.unmappedProgrammeCount);
        assertEquals(1, database.epgProgrammeDao().countSourceContributions("configured-a"));
        java.util.List<com.wodedianshi.tv.db.EpgProgrammeEntity> rows =
                database.epgProgrammeDao().getProgrammeWindow("cctv1", 1L, Long.MAX_VALUE);
        assertEquals(1, rows.size());
        assertEquals("完整快照旧节目", rows.get(0).title);
    }
}
