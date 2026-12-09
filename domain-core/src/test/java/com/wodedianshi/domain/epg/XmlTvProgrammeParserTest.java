package com.wodedianshi.domain.epg;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.*;

public class XmlTvProgrammeParserTest {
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

    @Test public void parsesOptionalProviderCatchupIdWithoutInventingOne() throws Exception {
        String xml="<tv>"
                +"<programme channel=\"cctv1\" catchup-id=\"archive/episode 42\" "
                +"start=\"20261206120000 +0000\" stop=\"20261206130000 +0000\">"
                +"<title>有回看编号</title></programme>"
                +"<programme channel=\"cctv1\" start=\"20261206130000 +0000\" "
                +"stop=\"20261206140000 +0000\"><title>无回看编号</title></programme></tv>";
        List<XmlTvProgrammeParser.Programme> rows=parse(xml,10);
        assertEquals(2,rows.size());
        assertEquals("archive/episode 42",rows.get(0).catchupId);
        assertEquals("",rows.get(1).catchupId);
    }

    @Test public void interpretsMissingOffsetAsUtcNotChinaLocalTime() throws Exception {
        String xml = "<tv><programme channel=\"cctv1\" start=\"20261206120000\" "
                + "stop=\"20261206130000\"><title>午间新闻</title></programme></tv>";
        List<XmlTvProgrammeParser.Programme> rows = parse(xml, 10);
        assertEquals(1, rows.size());
        long expectedUtcStart = parse("20261206120000 +0000");
        assertEquals(expectedUtcStart, rows.get(0).startMillis);
        assertEquals(60L * 60L * 1000L, rows.get(0).endMillis - rows.get(0).startMillis);
    }

    @Test public void equivalentExplicitAndImplicitUtcTimestampsResolveToSameInstant() throws Exception {
        String implicit = "<tv><programme channel=\"cctv1\" start=\"20261206120000\" "
                + "stop=\"20261206130000\"><title>节目</title></programme></tv>";
        String explicit = "<tv><programme channel=\"cctv1\" start=\"20261206120000 +0000\" "
                + "stop=\"20261206130000 +0000\"><title>节目</title></programme></tv>";
        assertEquals(parse(implicit, 10).get(0).startMillis,
                parse(explicit, 10).get(0).startMillis);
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

    @Test public void dropsOversizedProviderCatchupIdsWithoutDroppingProgramme() throws Exception {
        char[] chars = new char[1025];
        java.util.Arrays.fill(chars, 'x');
        String oversizedId = new String(chars);
        String xml = "<tv><programme channel=\"cctv1\" catchup-id=\"" + oversizedId + "\" "
                + "start=\"20261206120000 +0000\" stop=\"20261206130000 +0000\">"
                + "<title>节目仍可观看</title></programme></tv>";
        List<XmlTvProgrammeParser.Programme> rows = parse(xml, 10);
        assertEquals(1, rows.size());
        assertEquals("节目仍可观看", rows.get(0).title);
        assertEquals("", rows.get(0).catchupId);
    }

    @Test public void acceptsCatchupIdAtMaximumAllowedLength() throws Exception {
        char[] chars = new char[1024];
        java.util.Arrays.fill(chars, 'x');
        String validId = new String(chars);
        String xml = "<tv><programme channel=\"cctv1\" catchup-id=\"" + validId + "\" "
                + "start=\"20261206120000 +0000\" stop=\"20261206130000 +0000\">"
                + "<title>边界节目</title></programme></tv>";
        List<XmlTvProgrammeParser.Programme> rows = parse(xml, 10);
        assertEquals(1, rows.size());
        assertEquals(validId, rows.get(0).catchupId);
    }

    private static List<XmlTvProgrammeParser.Programme> parse(String xml, int limit)
            throws Exception {
        return XmlTvProgrammeParser.parse(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), limit);
    }

    private static long parse(String timestamp) throws Exception {
        String xml = "<tv><programme channel=\"cctv1\" start=\"" + timestamp + "\" "
                + "stop=\"20261206130000 +0000\"><title>节目</title></programme></tv>";
        return XmlTvProgrammeParser.parse(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), 1)
                .get(0).startMillis;
    }
}
