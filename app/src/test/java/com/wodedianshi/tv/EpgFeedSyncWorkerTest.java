package com.wodedianshi.tv;

import com.wodedianshi.domain.epg.XmlTvProgrammeParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public class EpgFeedSyncWorkerTest {
    private byte[] gzip(String xml) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(xml.getBytes(StandardCharsets.UTF_8));
        }
        return output.toByteArray();
    }



    @Test public void cntvWorkerDispatchUsesProviderModeBeforeXmltvUrlValidation() {
        assertTrue(EpgFeedSyncWorker.isCntvProvider("cntv"));
        assertFalse(EpgFeedSyncWorker.isCntvProvider(null));
        assertFalse(EpgFeedSyncWorker.isCntvProvider(""));
        assertFalse(EpgFeedSyncWorker.isCntvProvider("unknown"));
    }

    @Test public void cntvSevenDayWindowUsesBeijingDateNotDeviceTimezone() {
        java.util.TimeZone original = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Los_Angeles"));
            long instant = java.time.Instant.parse("2026-12-10T01:00:00Z").toEpochMilli();
            assertEquals(java.util.Arrays.asList("20261210", "20261209", "20261208",
                    "20261207", "20261206", "20261205", "20261204"),
                    EpgFeedSyncWorker.cntvSevenDayDates(instant));
        } finally {
            java.util.TimeZone.setDefault(original);
        }
    }

    @Test public void cntvRequestUsesExplicitProviderIdAndBeijingCalendarDate() {
        assertEquals("https://api.cntv.cn/epg/getEpgInfoByChannelNew?c=cctv1&serviceId=tvcctv&d=20261209",
                EpgFeedSyncWorker.buildCntvUrl("cctv1", "20261209"));
    }

    @Test public void cntvRequestRejectsMalformedDateAndChannelIdentity() {
        try {
            EpgFeedSyncWorker.buildCntvUrl("cctv1", "20261340");
            fail("invalid calendar date must be rejected");
        } catch (IllegalArgumentException expected) { }
        try {
            EpgFeedSyncWorker.buildCntvUrl("CCTV 1", "20261209");
            fail("display labels must not be accepted as provider IDs");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void cntvRequestDateIsIndependentOfDeviceTimezone() {
        java.util.TimeZone original = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Los_Angeles"));
            assertTrue(EpgFeedSyncWorker.buildCntvUrl("cctv1", "20261210").endsWith("&d=20261210"));
        } finally {
            java.util.TimeZone.setDefault(original);
        }
    }

    @Test public void decodesGzipXmltvAdvertisedByPlaylistUrl() throws Exception {
        String xml = "<tv><programme start=\"20261208010000 +0000\" "
                + "stop=\"20261208020000 +0000\" channel=\"cctv1\">"
                + "<title lang=\"zh\">新闻联播</title></programme></tv>";
        try (InputStream decoded = EpgFeedSyncWorker.decodeXmlTvStream(
                new ByteArrayInputStream(gzip(xml)),
                "https://epg.example/guide.xml.gz", "application/octet-stream", "identity")) {
            List<XmlTvProgrammeParser.Programme> programmes =
                    XmlTvProgrammeParser.parse(decoded, 10);
            assertEquals(1, programmes.size());
            assertEquals("新闻联播", programmes.get(0).title);
        }
    }

    @Test public void decodesGzipWhenServerMarksContentEncoding() throws Exception {
        String xml = "<tv><programme start=\"20261208010000 +0000\" "
                + "stop=\"20261208020000 +0000\" channel=\"cctv1\">"
                + "<title>新闻</title></programme></tv>";
        try (InputStream decoded = EpgFeedSyncWorker.decodeXmlTvStream(
                new ByteArrayInputStream(gzip(xml)),
                "https://epg.example/guide.xml", "application/xml", "gzip")) {
            assertEquals(1, XmlTvProgrammeParser.parse(decoded, 10).size());
        }
    }
}
