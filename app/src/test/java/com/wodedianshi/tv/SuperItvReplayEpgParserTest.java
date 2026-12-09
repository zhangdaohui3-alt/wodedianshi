package com.wodedianshi.tv;

import com.wodedianshi.tv.db.ReplayEpgProgrammeEntity;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SuperItvReplayEpgParserTest {
    @Test public void parsesObservedFieldsAndPreservesProviderTimeUnits() {
        List<ReplayEpgProgrammeEntity> rows = SuperItvReplayEpgParser.parse(
                "[{\"t\":\"新闻联播\",\"path\":\"archive/abc\","
                + "\"status\":\"1\",\"st\":1740000000,\"et\":1740001800}]",
                "replay-feed", "canonical-cctv1", "cctv1", 1740001000L);

        assertEquals(1, rows.size());
        ReplayEpgProgrammeEntity row = rows.get(0);
        assertEquals("新闻联播", row.title);
        assertEquals("archive/abc", row.path);
        assertEquals("1", row.status);
        assertEquals(1740000000L, row.startEpochSeconds);
        assertEquals(1740001800L, row.endEpochSeconds);
        assertEquals("cctv1", row.providerChannelId);
    }

    @Test public void rejectsInvalidTimesAndDeduplicatesExactProgrammeRows() {
        String payload = "["
                + "{\"t\":\"有效节目\",\"path\":\"p1\",\"status\":\"1\",\"st\":100,\"et\":200},"
                + "{\"t\":\"有效节目\",\"path\":\"p1\",\"status\":\"1\",\"st\":100,\"et\":200},"
                + "{\"t\":\"结束时间错误\",\"st\":200,\"et\":200},"
                + "{\"t\":\"缺开始时间\",\"st\":0,\"et\":200},"
                + "{\"t\":\"\",\"st\":100,\"et\":200}]";
        List<ReplayEpgProgrammeEntity> rows = SuperItvReplayEpgParser.parse(
                payload, "feed", "channel", "provider", 300L);
        assertEquals(1, rows.size());
        assertEquals("有效节目", rows.get(0).title);
    }

    @Test public void malformedOrUnownedPayloadReturnsNoRows() {
        assertTrue(SuperItvReplayEpgParser.parse("not-json",
                "feed", "channel", "provider", 300L).isEmpty());
        assertTrue(SuperItvReplayEpgParser.parse("[]",
                "", "channel", "provider", 300L).isEmpty());
    }
}
