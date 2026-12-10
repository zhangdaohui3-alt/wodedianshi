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
public class MiguReplayEpgProviderTest {
    @Test public void parsesMiguHistoricalProgrammesIntoTheExactRoomAndProviderIdentity() {
        String json = "{\"body\":{\"program\":[{\"content\":["
                + "{\"contName\":\"新闻联播\",\"startTime\":1700000000000,\"endTime\":1700003600000},"
                + "{\"contName\":\"天气预报\",\"startTime\":1700003600000,\"endTime\":1700005400000},"
                + "{\"contName\":\"未来节目\",\"startTime\":1700009000000,\"endTime\":1700010000000},"
                + "{\"contName\":\"无效节目\",\"startTime\":1700008000000,\"endTime\":1700007000000}"
                + "]}]}}";
        List<EpgProgrammeEntity> rows = MiguReplayEpgProvider.parseResponse(
                json, "migu-feed-a", "room-channel-1", "CCTV1", 1700006000000L,
                1699990000000L, 1700007000000L);
        assertEquals(2, rows.size());
        assertEquals("migu-feed-a", rows.get(0).feedId);
        assertEquals("room-channel-1", rows.get(0).channelId);
        assertEquals("CCTV1", rows.get(0).providerChannelId);
        assertEquals("新闻联播", rows.get(0).title);
        assertEquals(1700000000000L, rows.get(0).startMillis);
        assertEquals(1700003600000L, rows.get(0).endMillis);
    }

    @Test public void supportsSecondBasedAndMillisecondBasedMiguTimes() {
        String json = "{\"body\":{\"program\":[{\"content\":["
                + "{\"contName\":\"秒级时间\",\"startTime\":1700000000,\"endTime\":1700000600},"
                + "{\"contName\":\"毫秒字符串\",\"startTime\":\"1700000600000\",\"endTime\":\"1700001200000\"}"
                + "]}]}}";
        List<EpgProgrammeEntity> rows = MiguReplayEpgProvider.parseResponse(
                json, "migu-feed-b", "room-channel-2", "CCTV2", 1700002000000L,
                1699999000000L, 1700002000000L);
        assertEquals(2, rows.size());
        assertEquals(1700000000000L, rows.get(0).startMillis);
        assertEquals(1700000600000L, rows.get(1).startMillis);
    }

    @Test public void rejectsMalformedOrUnmappedMiguResponses() {
        assertTrue(MiguReplayEpgProvider.parseResponse("not-json",
                "migu-feed", "room-channel", "CCTV1", 1700000000000L,
                1699990000000L, 1700010000000L).isEmpty());
        assertTrue(MiguReplayEpgProvider.parseResponse("{\"body\":{}}",
                "migu-feed", "room-channel", "CCTV1", 1700000000000L,
                1699990000000L, 1700010000000L).isEmpty());
    }
    @Test public void keepsCntvEpgMetadataWhenChannelHasNoTvgIdentity() {
        assertEquals("cntv:cctv1",
                MiguReplayEpgProvider.cntvMetadataIdentity("", "cctv1"));
        assertEquals("cctv1.cn",
                MiguReplayEpgProvider.cntvMetadataIdentity(" cctv1.cn ", "cctv1"));
    }

    @Test public void mapsOnlyKnownCctvChannelAliasesToCntvProgrammeIds() {
        assertEquals("cctv1", MiguReplayEpgProvider.cntvChannelCode("CCTV-1 综合", ""));
        assertEquals("cctv5plus", MiguReplayEpgProvider.cntvChannelCode("CCTV5+体育赛事", ""));
        assertEquals("cctvjilu", MiguReplayEpgProvider.cntvChannelCode("CCTV9纪录", ""));
        assertEquals("cctvchild", MiguReplayEpgProvider.cntvChannelCode("", "CCTV14少儿"));
        assertEquals("cctveurope", MiguReplayEpgProvider.cntvChannelCode("CCTV4欧洲", ""));
        assertEquals("cctvamerica", MiguReplayEpgProvider.cntvChannelCode("CCTV4美洲", ""));
        assertNull(MiguReplayEpgProvider.cntvChannelCode("江苏卫视", ""));
    }

    @Test public void parsesCntvSecondTimestampsIntoTheExactMiguReplayIdentity() {
        String json = "{\"cctv1\":{\"program\":["
                + "{\"t\":\"新闻联播\",\"st\":1700000000,\"et\":1700001800},"
                + "{\"t\":\"天气预报\",\"st\":1700001800,\"et\":1700003600},"
                + "{\"t\":\"无效节目\",\"st\":1700005000,\"et\":1700004000}"
                + "]}}";
        List<EpgProgrammeEntity> rows = MiguReplayEpgProvider.parseCntvResponse(
                json, "cctv1", "cntv-feed-a", "room-cctv1", "migu:923287154",
                1700006000000L, 1699999000000L, 1700004000000L);
        assertEquals(2, rows.size());
        assertEquals("cntv-feed-a", rows.get(0).feedId);
        assertEquals("room-cctv1", rows.get(0).channelId);
        assertEquals("migu:923287154", rows.get(0).providerChannelId);
        assertEquals("新闻联播", rows.get(0).title);
        assertEquals(1700000000000L, rows.get(0).startMillis);
        assertEquals(1700001800000L, rows.get(0).endMillis);
    }

    @Test public void parsesCntvGetEpgInfoByChannelNewDataListSchema() {
        String json = "{\"data\":{\"cctv1\":{\"list\":["
                + "{\"title\":\"新闻联播\",\"startTime\":1700000000,\"endTime\":1700001800},"
                + "{\"title\":\"天气预报\",\"startTime\":1700001800000,\"endTime\":1700003600000}"
                + "]}}}";
        List<EpgProgrammeEntity> rows = MiguReplayEpgProvider.parseCntvResponse(
                json, "cctv1", "cntv-feed-new", "room-cctv1", "cctv1",
                1700006000000L, 1699999000000L, 1700004000000L);
        assertEquals(2, rows.size());
        assertEquals("新闻联播", rows.get(0).title);
        assertEquals(1700000000000L, rows.get(0).startMillis);
        assertEquals(1700001800000L, rows.get(0).endMillis);
        assertEquals("天气预报", rows.get(1).title);
    }

    @Test public void parsesCntvJsonpAndLegacyProgramSchema() {
        String json = "callback123({\"cctv1\":{\"program\":["
                + "{\"t\":\"焦点访谈\",\"st\":1700000000,\"et\":1700001800}"
                + "]}});";
        List<EpgProgrammeEntity> rows = MiguReplayEpgProvider.parseCntvResponse(
                json, "cctv1", "cntv-feed-legacy", "room-cctv1", "cctv1",
                1700006000000L, 1699999000000L, 1700004000000L);
        assertEquals(1, rows.size());
        assertEquals("焦点访谈", rows.get(0).title);
        assertEquals(1700000000000L, rows.get(0).startMillis);
    }

    @Test public void prefersMiguProgrammeRowsOverCntvFallbackRows() {
        MiguReplayEpgProvider.DayResult migu = new MiguReplayEpgProvider.DayResult(
                true, java.util.Collections.singletonList(new EpgProgrammeEntity(
                        "migu", "room", "cctv1", 1000L, 2000L, "咪咕节目", "", 3000L)));
        MiguReplayEpgProvider.DayResult cntv = new MiguReplayEpgProvider.DayResult(
                true, java.util.Collections.singletonList(new EpgProgrammeEntity(
                        "migu", "room", "cctv1", 1000L, 2000L, "CNTV节目", "", 3000L)));
        assertSame(migu, MiguReplayEpgProvider.preferMiguThenCntv(migu, cntv));
    }

    @Test public void usesCntvProgrammeRowsWhenMiguHasNoUsableRows() {
        MiguReplayEpgProvider.DayResult migu = new MiguReplayEpgProvider.DayResult(
                true, java.util.Collections.emptyList());
        MiguReplayEpgProvider.DayResult cntv = new MiguReplayEpgProvider.DayResult(
                true, java.util.Collections.singletonList(new EpgProgrammeEntity(
                        "migu", "room", "cctv1", 1000L, 2000L, "CNTV节目", "", 3000L)));
        assertSame(cntv, MiguReplayEpgProvider.preferMiguThenCntv(migu, cntv));
    }

    @Test public void tenDateLookupFitsInsideTheReplayUiDeadline() {
        assertEquals(5, MiguReplayEpgProvider.MAX_CONCURRENT_DAYS);
        // Five concurrent dates per wave: two 17-second waves cover ten dates.
        assertEquals(17L, MiguReplayEpgProvider.PER_DAY_TIMEOUT_SECONDS);
        assertTrue(MiguReplayEpgProvider.worstCaseLookupMillis(10)
                < MiguReplayEpgProvider.LOOKUP_TIMEOUT_MS);
        assertEquals(34000L, MiguReplayEpgProvider.worstCaseLookupMillis(10));
    }

    @Test public void chinaDaysIncludesBothEdgesWhenCorrectionWindowSpansTenDates() {
        java.util.Calendar start = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Asia/Shanghai"));
        start.clear();
        start.set(2026, java.util.Calendar.DECEMBER, 2, 23, 0, 0);
        java.util.Calendar end = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Asia/Shanghai"));
        end.clear();
        end.set(2026, java.util.Calendar.DECEMBER, 11, 1, 0, 0);
        List<String> days = MiguReplayEpgProvider.chinaDays(
                start.getTimeInMillis(), end.getTimeInMillis());
        assertEquals(10, days.size());
        assertEquals("20261202", days.get(0));
        assertEquals("20261211", days.get(9));
    }

    @Test public void acceptsMiguResponseWhenOnlyLaterProgramBlockHasContent() {
        String json = "{\"body\":{\"program\":["
                + "{\"content\":[]},"
                + "{\"content\":[{\"contName\":\"CCTV1节目\","
                + "\"startTime\":1700000000000,\"endTime\":1700001800000}]}"
                + "]}}";
        assertTrue(MiguReplayEpgProvider.hasProgrammeArray(json));
        assertFalse(MiguReplayEpgProvider.hasProgrammeArray(
                "{\"body\":{\"program\":[{},null]}}"));
    }

    @Test public void parsesProgrammeContentFromEveryMiguProgramBlock() {
        String json = "{\"body\":{\"program\":["
                + "{\"content\":[]},"
                + "{\"content\":[{\"contName\":\"第二节目块新闻\","
                + "\"startTime\":1700000000000,\"endTime\":1700001800000}]},"
                + "{\"content\":[{\"contName\":\"第三节目块天气\","
                + "\"startTime\":1700001800000,\"endTime\":1700003600000}]}"
                + "]}}";
        List<EpgProgrammeEntity> rows = MiguReplayEpgProvider.parseResponse(
                json, "migu-feed-multi", "room-channel-multi", "CCTV1",
                1700004000000L, 1699999000000L, 1700004000000L);
        assertEquals(2, rows.size());
        assertEquals("第二节目块新闻", rows.get(0).title);
        assertEquals("第三节目块天气", rows.get(1).title);
    }


    @Test public void emptyHistoricalDaysRetrySoonerThanDaysWithRealProgrammes() {
        long now = 1700000000000L;
        assertTrue(MiguReplayEpgProvider.isDayCacheFresh(
                now, now - 3L * 60L * 60L * 1000L, 0L));
        assertFalse(MiguReplayEpgProvider.isDayCacheFresh(
                now, now - 5L * 60L * 60L * 1000L, 0L));
        assertTrue(MiguReplayEpgProvider.isDayCacheFresh(
                now, 0L, now - 10L * 60L * 1000L));
        assertFalse(MiguReplayEpgProvider.isDayCacheFresh(
                now, 0L, now - 16L * 60L * 1000L));
        assertFalse(MiguReplayEpgProvider.isDayCacheFresh(
                now, 0L, now + 1L));
        assertEquals(15L * 60L * 1000L, MiguReplayEpgProvider.EMPTY_CACHE_MILLIS);
    }

    @Test public void negativeHistoricalCacheExpiresAtFifteenMinutes() {
        long now = 1700000000000L;
        long negativeAt = now - MiguReplayEpgProvider.EMPTY_CACHE_MILLIS;
        assertFalse(MiguReplayEpgProvider.isFreshCacheEntry(
                now, negativeAt, MiguReplayEpgProvider.EMPTY_CACHE_MILLIS));
        assertTrue(MiguReplayEpgProvider.isFreshCacheEntry(
                now, negativeAt + 1L, MiguReplayEpgProvider.EMPTY_CACHE_MILLIS));
    }

}
