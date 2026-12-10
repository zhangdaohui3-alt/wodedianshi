package com.wodedianshi.tv;

import com.wodedianshi.domain.epg.XmlTvProgrammeParser;

import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class CntvEpgResponseParserTest {
    private static final String JSON = "{\"data\":{\"cctv1\":{\"list\":["
            + "{\"startTime\":1796865600,\"endTime\":1796869200,\"title\":\"新闻联播\",\"desc\":\"央视新闻\"},"
            + "{\"startTime\":\"1796869200\",\"endTime\":\"1796872800\",\"title\":\"焦点访谈\"}"
            + "]}}}";

    @Test public void parsesCntvEpochSecondsWithoutUsingDeviceTimezone() throws Exception {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            List<XmlTvProgrammeParser.Programme> rows =
                    CntvEpgResponseParser.parse(JSON, "cctv1");
            assertEquals(2, rows.size());
            assertEquals("cctv1", rows.get(0).providerChannelId);
            assertEquals("新闻联播", rows.get(0).title);
            assertEquals(1796865600000L, rows.get(0).startMillis);
            assertEquals(3600000L, rows.get(0).endMillis - rows.get(0).startMillis);
            assertEquals("", rows.get(0).catchupId);
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test public void unwrapsSingleJsonpCallback() throws Exception {
        List<XmlTvProgrammeParser.Programme> rows =
                CntvEpgResponseParser.parse("try{callback(" + JSON + ");}catch(e){}", "cctv1");
        assertEquals(2, rows.size());
    }

    @Test public void skipsInvalidIntervalsAndEmptyTitles() throws Exception {
        String json = "{\"data\":{\"cctv1\":{\"list\":["
                + "{\"startTime\":10,\"endTime\":9,\"title\":\"反向\"},"
                + "{\"startTime\":10,\"endTime\":11,\"title\":\"\"},"
                + "{\"startTime\":\"bad\",\"endTime\":11,\"title\":\"无效时间\"},"
                + "{\"startTime\":10,\"endTime\":11,\"title\":\"有效节目\"}"
                + "]}}}";
        List<XmlTvProgrammeParser.Programme> rows =
                CntvEpgResponseParser.parse(json, "cctv1");
        assertEquals(1, rows.size());
        assertEquals("有效节目", rows.get(0).title);
    }

    @Test public void rejectsMissingChannelListAndInvalidJsonpEnvelope() throws Exception {
        try {
            CntvEpgResponseParser.parse("{\"data\":{}}", "cctv1");
            fail("missing channel list must fail");
        } catch (JSONException expected) {
            assertTrue(expected.getMessage().contains("programme list"));
        }
        try {
            CntvEpgResponseParser.parse("alert(1);", "cctv1");
            fail("script must not be evaluated or accepted");
        } catch (JSONException expected) {
            // Expected: only a JSONP envelope containing a JSON object is accepted.
        }
    }

    @Test public void rejectsEmptyProviderChannelId() throws Exception {
        try {
            CntvEpgResponseParser.parse(JSON, " ");
            fail("channel identity is mandatory");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    @Test public void refusesOversizedProgrammePayload() throws Exception {
        StringBuilder list = new StringBuilder();
        for (int i = 0; i <= CntvEpgResponseParser.MAX_PROGRAMMES; i++) {
            if (i > 0) list.append(',');
            list.append("{\"startTime\":10,\"endTime\":11,\"title\":\"节目\"}");
        }
        String json = "{\"data\":{\"cctv1\":{\"list\":[" + list + "]}}}";
        try {
            CntvEpgResponseParser.parse(json, "cctv1");
            fail("oversized payload must fail closed");
        } catch (JSONException expected) {
            assertTrue(expected.getMessage().contains("limit"));
        }
    }
}
