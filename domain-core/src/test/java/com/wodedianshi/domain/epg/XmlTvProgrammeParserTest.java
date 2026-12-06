package com.wodedianshi.domain.epg;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.*;

public class XmlTvProgrammeParserTest {
    private static final TimeZone CHINA = TimeZone.getTimeZone("GMT+08:00");

    @Test public void parsesChineseTitleAndExplicitOffsets() throws Exception {
        String xml = "<tv><programme channel=\"cctv1\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\">"
                + "<title lang=\"en\">News</title><title lang=\"zh-CN\">新闻联播</title>"
                + "<desc>央视节目</desc></programme></tv>";
        List<XmlTvProgrammeParser.Programme> rows = parse(xml, 10);
        assertEquals(1, rows.size());
        XmlTvProgrammeParser.Programme row = rows.get(0);
        assertEquals("cctv1", row.providerChannelId);
        assertEquals("新闻联播", row.title);
        assertEquals("央视节目", row.description);
        assertEquals(60L * 60L * 1000L, row.endMillis - row.startMillis);
    }

    @Test public void usesExplicitCallerTimezoneWhenOffsetIsAbsent() throws Exception {
        String xml = "<tv><programme channel=\"cctv1\" start=\"20261206120000\" "
                + "stop=\"20261206130000\"><title>午间新闻</title></programme></tv>";
        List<XmlTvProgrammeParser.Programme> rows = parse(xml, 10);
        assertEquals(1, rows.size());
        assertEquals(60L * 60L * 1000L, rows.get(0).endMillis - rows.get(0).startMillis);
    }

    @Test public void skipsInvalidIntervalsAndMissingIdentityOrTitle() throws Exception {
        String xml = "<tv>"
                + "<programme channel=\"cctv1\" start=\"20261206130000 +0800\" "
                + "stop=\"20261206120000 +0800\"><title>反向时间</title></programme>"
                + "<programme channel=\"\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\"><title>无频道</title></programme>"
                + "<programme channel=\"cctv1\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\"></programme></tv>";
        assertTrue(parse(xml, 10).isEmpty());
    }

    @Test public void rejectsDoctypeAndExternalEntityDocuments() throws Exception {
        String xml = "<!DOCTYPE tv [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<tv><programme channel=\"cctv1\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\"><title>&x;</title></programme></tv>";
        try {
            parse(xml, 10);
            fail("DOCTYPE must be rejected");
        } catch (org.xml.sax.SAXException expected) {
            // Expected: DTD and external entities are disabled.
        }
    }

    @Test public void enforcesProgrammeLimitInsteadOfReturningPartialData() throws Exception {
        String programme = "<programme channel=\"cctv1\" start=\"20261206120000 +0800\" "
                + "stop=\"20261206130000 +0800\"><title>节目</title></programme>";
        try {
            parse("<tv>" + programme + programme + "</tv>", 1);
            fail("limit must fail closed");
        } catch (org.xml.sax.SAXException expected) {
            assertTrue(expected.getMessage().contains("limit"));
        }
    }

    private static List<XmlTvProgrammeParser.Programme> parse(String xml, int limit)
            throws Exception {
        return XmlTvProgrammeParser.parse(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), CHINA, limit);
    }
}
