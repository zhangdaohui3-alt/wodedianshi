package com.wodedianshi.tv;

import static org.junit.Assert.*;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CntvEpgPolicyTest {
    @Test public void rejectsConflictingAliasesAndMapsKnownCctvVariants() {
        assertEquals("cctv1", CntvEpgPolicy.channelCode("CCTV-1 综合", ""));
        assertEquals("cctv5plus", CntvEpgPolicy.channelCode("CCTV5+体育赛事", ""));
        assertEquals("cctvjilu", CntvEpgPolicy.channelCode("CCTV9纪录", ""));
        assertEquals("cctvchild", CntvEpgPolicy.channelCode("", "CCTV14少儿"));
        assertEquals("cctveurope", CntvEpgPolicy.channelCode("CCTV4欧洲", ""));
        assertEquals("cctvamerica", CntvEpgPolicy.channelCode("CCTV4美洲", ""));
        assertNull(CntvEpgPolicy.channelCode("CCTV-1 综合", "CCTV-10 科教"));
        assertNull(CntvEpgPolicy.channelCode("CCTV18", ""));
    }

    @Test public void parsesExactWindowAndPreservesProviderIdentity() {
        String json = "{\"cctv1\":{\"program\":["
                + "{\"t\":\"新闻联播\",\"st\":1700000000,\"et\":1700001800},"
                + "{\"t\":\"天气预报\",\"st\":1700001800,\"et\":1700003600},"
                + "{\"t\":\"窗外节目\",\"st\":1700005000,\"et\":1700006000}]}}";
        List<EpgProgrammeEntity> rows = CntvEpgPolicy.parseResponse(json, "cctv1",
                "yangshipin-feed", "room-cctv1", "CCTV1", 1700006000000L,
                1699999000000L, 1700003600000L);
        assertEquals(2, rows.size());
        assertEquals("yangshipin-feed", rows.get(0).feedId);
        assertEquals("room-cctv1", rows.get(0).channelId);
        assertEquals("CCTV1", rows.get(0).providerChannelId);
        assertEquals("新闻联播", rows.get(0).title);
        assertEquals(1700000000000L, rows.get(0).startMillis);
    }

    @Test public void chinaDateWindowUsesShanghaiCalendarAndCapsDates() {
        java.util.Calendar start = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Asia/Shanghai"));
        start.clear();
        start.set(2026, java.util.Calendar.DECEMBER, 2, 23, 0, 0);
        java.util.Calendar end = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Asia/Shanghai"));
        end.clear();
        end.set(2026, java.util.Calendar.DECEMBER, 11, 1, 0, 0);
        List<String> days = CntvEpgPolicy.chinaDays(start.getTimeInMillis(), end.getTimeInMillis());
        assertEquals(10, days.size());
        assertEquals("20261202", days.get(0));
        assertEquals("20261211", days.get(9));
    }
}
