package com.wodedianshi.tv.epg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.wodedianshi.tv.EpgProgrammePolicy;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.xml.sax.SAXException;

public class XmlTvIngestionParserTest {
    private static ByteArrayInputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void parsesOnlyExplicitlyMappedChannelsAndKeepsReplayIdsUnscoped() throws Exception {
        String xml = "<tv><programme channel='xml-cctv1' start='20261201190000 +0800' stop='20261201193000 +0800'>"
                + "<title>新闻联播</title><desc>晚间新闻节目</desc><episode-num system='xmltv_ns'>1.2.</episode-num>"
                + "</programme><programme channel='unknown' start='20261201190000 +0800' stop='20261201193000 +0800'>"
                + "<title>不应入库</title></programme></tv>";
        Map<String, String> mapping = new HashMap<String, String>();
        mapping.put("xml-cctv1", "cctv-1");

        XmlTvIngestionParser.ParseResult result =
                new XmlTvIngestionParser().parse(stream(xml), mapping);

        assertEquals(1, result.programmes.size());
        EpgProgrammePolicy.Programme programme = result.programmes.get(0);
        assertEquals("cctv-1", programme.channelId);
        assertEquals("新闻联播", programme.title);
        assertEquals("晚间新闻节目", programme.description);
        assertEquals(1, result.unmappedProgrammeCount);
        assertEquals("", programme.providerProgrammeIdFor("any-replay-provider"));
    }

    @Test public void capturesMultipleDisplayNamesForMappingWithoutGuessing() throws Exception {
        String xml = "<tv><channel id='xml-c1'><display-name>CCTV-1</display-name>"
                + "<display-name>中央一套</display-name></channel>"
                + "<programme channel='xml-c1' start='20261201190000 +0800' stop='20261201193000 +0800'>"
                + "<title>节目</title></programme></tv>";
        XmlTvIngestionParser.ParseResult result = new XmlTvIngestionParser().parse(
                stream(xml), Collections.<String,String>emptyMap());
        assertEquals(Arrays.asList("CCTV-1", "中央一套"), result.channelDisplayNames.get("xml-c1"));
        assertEquals(1, result.unmappedProgrammeCount);
        assertTrue(result.programmes.isEmpty());
    }

    @Test public void parsesOffsetAndOffsetFreeTimesAsBeijingLocalTime() throws Exception {
        String xml = "<tv>"
                + "<programme channel='a' start='20261201190000 +0800' stop='20261201193000 +0800'><title>A</title></programme>"
                + "<programme channel='a' start='20261201190000' stop='20261201193000'><title>B</title></programme>"
                + "</tv>";
        XmlTvIngestionParser.ParseResult result = new XmlTvIngestionParser().parse(
                stream(xml), Collections.singletonMap("a", "channel-a"));
        assertEquals(2, result.programmes.size());
        assertEquals(result.programmes.get(0).startMillis, result.programmes.get(1).startMillis);
    }

    @Test public void skipsInvalidTimesAndMissingTitles() throws Exception {
        String xml = "<tv>"
                + "<programme channel='a' start='20260230120000 +0000' stop='20260230130000 +0000'><title>bad date</title></programme>"
                + "<programme channel='a' start='20261201120000 +0000' stop='20261201130000 +0000'></programme>"
                + "</tv>";
        XmlTvIngestionParser.ParseResult result = new XmlTvIngestionParser().parse(
                stream(xml), Collections.singletonMap("a", "channel-a"));
        assertTrue(result.programmes.isEmpty());
        assertEquals(2, result.invalidProgrammeCount);
    }

    @Test public void rejectsDoctypeAndExternalEntityPayloads() throws Exception {
        String xml = "<!DOCTYPE tv [<!ENTITY x SYSTEM 'file:///etc/passwd'>]>"
                + "<tv><programme channel='a' start='20261201120000 +0000' stop='20261201130000 +0000'>"
                + "<title>&x;</title></programme></tv>";
        try {
            new XmlTvIngestionParser().parse(stream(xml), Collections.singletonMap("a", "channel-a"));
            fail("DOCTYPE must be rejected");
        } catch (SAXException expected) {
            assertTrue(expected.getMessage() != null);
        }
    }

    @Test public void enforcesInputAndProgrammeLimits() throws Exception {
        XmlTvIngestionParser byteLimited = new XmlTvIngestionParser(12, 10, 100);
        try {
            byteLimited.parse(stream("<tv><programme/></tv>"), Collections.singletonMap("a", "channel-a"));
            fail("input byte limit must be enforced");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("byte limit"));
        }

        XmlTvIngestionParser programmeLimited = new XmlTvIngestionParser(4096, 1, 100);
        try {
            programmeLimited.parse(stream("<tv><programme/><programme/></tv>"),
                    Collections.singletonMap("a", "channel-a"));
            fail("programme limit must be enforced");
        } catch (SAXException expected) {
            assertTrue(expected.getMessage().contains("programme limit"));
        }
    }

    @Test public void enforcesIndependentTextFieldLimitForTitleAndDescription() throws Exception {
        XmlTvIngestionParser limited = new XmlTvIngestionParser(4096, 10, 8);
        for (String field : new String[] {"title", "desc"}) {
            String xml = "<tv><programme channel='a' start='20261201120000 +0000' "
                    + "stop='20261201130000 +0000'><" + field + ">123456789</" + field
                    + "></programme></tv>";
            try {
                limited.parse(stream(xml), Collections.singletonMap("a", "channel-a"));
                fail("oversized " + field + " must be rejected");
            } catch (SAXException expected) {
                assertTrue(expected.getMessage().contains("text field limit"));
            }
        }
    }
}
