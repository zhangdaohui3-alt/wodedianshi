package com.wodedianshi.tv;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;
import static org.junit.Assert.*;

public class XmlTvProgrammeParserTest {
    private XmlTvProgrammeParser parser() {
        Map<String, String> ids = new HashMap<>();
        ids.put("xml-cctv1", "channel:cctv1");
        return new XmlTvProgrammeParser(ids, TimeZone.getTimeZone("UTC"));
    }

    private XmlTvProgrammeParser.ParseResult parse(String xml) throws Exception {
        return parser().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void parsesXmlTvProgrammeAndExplicitTimezone() throws Exception {
        XmlTvProgrammeParser.ParseResult result = parse(
                "<tv><programme channel=\"xml-cctv1\" start=\"20261201120000 +0800\" stop=\"20261201123000 +0800\">"
                + "<title> 新闻联播 </title><desc> 晚间新闻 </desc></programme></tv>");
        assertEquals(1, result.programmes.size());
        EpgProgrammePolicy.Programme programme = result.programmes.get(0);
        assertEquals("channel:cctv1", programme.channelId);
        assertEquals("新闻联播", programme.title);
        assertEquals("晚间新闻", programme.description);
        assertEquals(1796097600000L, programme.startMillis);
    }

    @Test public void missingOffsetUsesExplicitFallbackTimezone() throws Exception {
        XmlTvProgrammeParser.ParseResult result = new XmlTvProgrammeParser(
                Collections.singletonMap("xml-cctv1", "channel:cctv1"),
                TimeZone.getTimeZone("America/Los_Angeles"))
                .parse(new ByteArrayInputStream(("<tv><programme channel=\"xml-cctv1\" "
                        + "start=\"20261201120000\" stop=\"20261201130000\">"
                        + "<title>午间新闻</title></programme></tv>")
                        .getBytes(StandardCharsets.UTF_8)));
        assertEquals(1, result.programmes.size());
        assertEquals(1796155200000L, result.programmes.get(0).startMillis);
    }

    @Test public void unmappedChannelsAreNotGuessedFromDisplayNames() throws Exception {
        XmlTvProgrammeParser.ParseResult result = parse(
                "<tv><programme channel=\"unknown\" start=\"20261201120000 +0000\" "
                + "stop=\"20261201130000 +0000\"><title>CCTV-1</title></programme></tv>");
        assertTrue(result.programmes.isEmpty());
        assertEquals(1, result.unmappedProgrammeCount);
    }

    @Test public void malformedTimeOrEmptyTitleIsRejectedAndCounted() throws Exception {
        XmlTvProgrammeParser.ParseResult result = parse(
                "<tv><programme channel=\"xml-cctv1\" start=\"bad\" stop=\"20261201130000 +0000\">"
                + "<title>新闻</title></programme>"
                + "<programme channel=\"xml-cctv1\" start=\"20261201120000 +0000\" "
                + "stop=\"20261201130000 +0000\"><title> </title></programme></tv>");
        assertTrue(result.programmes.isEmpty());
        assertEquals(2, result.malformedProgrammeCount);
    }

    @Test public void duplicateProgrammeRowsAreMergedByCorePolicy() throws Exception {
        XmlTvProgrammeParser.ParseResult result = parse(
                "<tv><programme channel=\"xml-cctv1\" start=\"20261201120000 +0000\" "
                + "stop=\"20261201123000 +0000\"><title>新闻</title></programme>"
                + "<programme channel=\"xml-cctv1\" start=\"20261201120000 +0000\" "
                + "stop=\"20261201124000 +0000\"><title> 新闻 </title><desc>详细介绍</desc></programme></tv>");
        assertEquals(1, result.programmes.size());
        assertEquals(1796128800000L, result.programmes.get(0).endMillis);
        assertEquals(1, result.deduplicatedProgrammeCount);
    }

    @Test public void rejectsDoctypeAndExternalEntityPayloads() throws Exception {
        String xml = "<!DOCTYPE tv [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<tv><programme channel=\"xml-cctv1\" start=\"20261201120000 +0000\" "
                + "stop=\"20261201130000 +0000\"><title>&x;</title></programme></tv>";
        try {
            parse(xml);
            fail("DOCTYPE must be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("XMLTV"));
        }
    }


    @Test public void rejectsOversizedProgrammeTextField() throws Exception {
        StringBuilder title = new StringBuilder();
        for (int i = 0; i <= XmlTvProgrammeParser.MAX_TITLE_CHARS; i++) title.append('字');
        String xml = "<tv><programme channel=\\"xml-cctv1\\" start=\\"20261201120000 +0000\\" "
                + "stop=\\"20261201130000 +0000\\"><title>" + title
                + "</title></programme></tv>";
        try {
            parse(xml);
            fail("oversized title must be rejected");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("XMLTV"));
        }
    }

    @Test public void enforcesProgrammeCountLimit() throws Exception {
        XmlTvProgrammeParser limited = new XmlTvProgrammeParser(
                Collections.singletonMap("xml-cctv1", "channel:cctv1"),
                TimeZone.getTimeZone("UTC"), 1);
        String xml = "<tv>"
                + "<programme channel=\"xml-cctv1\" start=\"20261201120000 +0000\" stop=\"20261201130000 +0000\"><title>A</title></programme>"
                + "<programme channel=\"xml-cctv1\" start=\"20261201130000 +0000\" stop=\"20261201140000 +0000\"><title>B</title></programme>"
                + "</tv>";
        try {
            limited.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            fail("programme limit must be enforced");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("XMLTV"));
        }
    }
}
