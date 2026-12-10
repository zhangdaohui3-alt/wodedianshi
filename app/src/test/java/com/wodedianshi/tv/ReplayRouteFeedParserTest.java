package com.wodedianshi.tv;

import com.wodedianshi.tv.db.ReplayRouteEntity;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class ReplayRouteFeedParserTest {
    @Test public void parsesSuperItvStyleReplayRowsWithoutTreatingEpgAsRoutes() {
        String json = "{\"replay_list\":["
                + "{\"ename\":\"CCTV-1\",\"src\":\"https://archive.example/cctv1?start=${utc:yyyyMMddHHmmss}&end=${utcend:yyyyMMddHHmmss}\","
                + "\"providerChannelId\":\"cctv1.provider\",\"catchupDays\":\"7\","
                + "\"isp\":\"cdn\",\"bt\":\"hd\",\"psize\":\"1080\","
                + "\"vfmt\":\"h264\",\"afmt\":\"aac\",\"timeshift\":\"1\","
                + "\"score\":9,\"work\":\"1\"},"
                + "{\"ename\":\"CCTV-2\",\"src\":\"file:///private/replay\",\"score\":10}"
                + "]}";
        ReplayRouteFeedParser.Result result =
                ReplayRouteFeedParser.parse("approved-feed", json, 1700000000000L);
        assertEquals(1, result.routes.size());
        assertEquals(1, result.rejectedRows);
        ReplayRouteEntity route = result.routes.get(0);
        assertEquals("approved-feed", route.feedId);
        assertEquals("CCTV-1", route.channelKey);
        assertEquals("cctv1.provider", route.providerChannelId);
        assertEquals("7", route.catchupDays);
        assertEquals("https://archive.example/cctv1?start=${utc:yyyyMMddHHmmss}&end=${utcend:yyyyMMddHHmmss}", route.sourceUrl);
        assertEquals("cdn", route.isp);
        assertEquals("1", route.timeshift);
        assertEquals(9, route.score);
    }

    @Test public void acceptsRootArrayAndWrappedDataArray() {
        String row = "{\"ename\":\"CCTV-新闻\",\"providerChannelId\":\"cctv-news\",\"catchupDays\":\"7\",\"src\":\"https://a.example/replay?start=${utc:yyyyMMddHHmmss}\"}";
        assertEquals(1, ReplayRouteFeedParser.parse("f", "[" + row + "]", 10L).routes.size());
        assertEquals(1, ReplayRouteFeedParser.parse("f", "{\"data\":[" + row + "]}", 10L).routes.size());
    }

    @Test public void acceptsEverySupportedTimePlaceholderFamily() {
        String[] templates = {
            "https://a.example/replay?start=${utc:yyyyMMddHHmmss}&end=${utcend:yyyyMMddHHmmss}",
            "https://a.example/replay?start=${lutc:yyyyMMddHHmmss}&end=${utcend:yyyyMMddHHmmss}",
            "https://a.example/replay?start=${start:yyyyMMddHHmmss}&end=${end:yyyyMMddHHmmss}",
            "https://a.example/replay?start=${now:yyyyMMddHHmmss}&end=${timestamp:yyyyMMddHHmmss}",
            "https://a.example/replay?start={utc}&end={utcend}&now={lutc}",
            "https://a.example/replay?start=${start}&end=${end}&now=${now}"
        };
        for (int i = 0; i < templates.length; i++) {
            String row = "{\\"ename\\":\\"CCTV-1\\",\\"providerChannelId\\":\\"cctv1\\","
                    + "\\"catchupDays\\":\\"7\\",\\"src\\":\\""
                    + templates[i] + "\\"}";
            assertEquals("template index " + i, 1,
                    ReplayRouteFeedParser.parse("f", "{\\"replay_list\\":[" + row + "]}", 10L)
                            .routes.size());
        }
    }

    @Test public void malformedOrEmptyFeedDoesNotProduceRoutes() {
        assertTrue(ReplayRouteFeedParser.parse("f", "not-json", 10L).routes.isEmpty());
        assertTrue(ReplayRouteFeedParser.parse("f", "{\"replay_list\":[]}", 10L).routes.isEmpty());
        assertTrue(ReplayRouteFeedParser.parse("f", "{\"replay_list\":[{\"ename\":\"CCTV-1\",\"src\":\"https://a.example/live\"}]}", 10L).routes.isEmpty());
        assertTrue(ReplayRouteFeedParser.parse("", "{\"replay_list\":[]}", 10L).routes.isEmpty());
    }
}
