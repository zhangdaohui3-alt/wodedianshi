package com.wodedianshi.tv.epg;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.TimeZone;
import org.junit.Test;
import org.xml.sax.SAXException;
import static org.junit.Assert.*;

public class XmltvProgrammeParserTest {
    private static ByteArrayInputStream xml(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void parsesProgrammeAndHonoursExplicitOffset() throws Exception {
        String document = "<tv><programme channel=\"cctv1\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\"><title>午间新闻</title>"
                + "<desc>央视一套</desc></programme></tv>";
        ArrayList<XmltvProgrammeParser.Programme> rows = new ArrayList<>();
        int count = XmltvProgrammeParser.parse(xml(document), TimeZone.getTimeZone("UTC"), rows::add);
        assertEquals(1, count);
        assertEquals(1, rows.size());
        assertEquals("cctv1", rows.get(0).channelId);
        assertEquals("午间新闻", rows.get(0).title);
        assertEquals("央视一套", rows.get(0).description);
        assertEquals(3_600_000L, rows.get(0).endMillis - rows.get(0).startMillis);
    }

    @Test public void timestampWithoutOffsetUsesProviderTimezoneNotDeviceTimezone()
            throws Exception {
        String document = "<tv><programme channel=\"cctv1\" start=\"20261206120000\" "
                + "stop=\"20261206130000\"><title>新闻</title></programme></tv>";
        ArrayList<XmltvProgrammeParser.Programme> rows = new ArrayList<>();
        XmltvProgrammeParser.parse(xml(document), TimeZone.getTimeZone("GMT+08:00"), rows::add);
        assertEquals(3_600_000L, rows.get(0).endMillis - rows.get(0).startMillis);
        assertEquals(4L * 60L * 60L * 1000L,
                1_796_550_000_000L - rows.get(0).startMillis,
                4L * 60L * 60L * 1000L);
    }

    @Test public void skipsInvalidBoundsAndMissingTitles() throws Exception {
        String document = "<tv>"
                + "<programme channel=\"a\" start=\"20261206130000 +0800\" stop=\"20261206120000 +0800\"><title>坏时间</title></programme>"
                + "<programme channel=\"b\" start=\"20261206120000 +0800\" stop=\"20261206130000 +0800\"></programme>"
                + "</tv>";
        ArrayList<XmltvProgrammeParser.Programme> rows = new ArrayList<>();
        assertEquals(0, XmltvProgrammeParser.parse(xml(document),
                TimeZone.getTimeZone("Asia/Shanghai"), rows::add));
        assertTrue(rows.isEmpty());
    }

    @Test(expected = SAXException.class)
    public void rejectsDoctypeAndExternalEntities() throws Exception {
        String document = "<!DOCTYPE tv [<!ENTITY x SYSTEM \\\"file:///etc/passwd\\\">]>"
                + "<tv><programme channel=\"x\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\"><title>&x;</title></programme></tv>";
        XmltvProgrammeParser.parse(xml(document), TimeZone.getTimeZone("Asia/Shanghai"), p -> {});
    }

    @Test public void boundsTextAndRejectsOversizedChannelIds() throws Exception {
        String longTitle = new String(new char[600]).replace("\\0", "X");
        String document = "<tv><programme channel=\"c\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\"><title>" + longTitle
                + "</title></programme><programme channel=\"" + new String(new char[257]).replace("\\0", "x")
                + "\" start=\"20261206120000 +0800\" stop=\"20261206130000 +0800\">"
                + "<title>ignored</title></programme></tv>";
        ArrayList<XmltvProgrammeParser.Programme> rows = new ArrayList<>();
        assertEquals(1, XmltvProgrammeParser.parse(xml(document),
                TimeZone.getTimeZone("Asia/Shanghai"), rows::add));
        assertEquals(512, rows.get(0).title.length());
    }
}
