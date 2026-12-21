package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodM3uParserTest {
    @Test public void findsOnlyMatchingVODEntriesAndPreservesGroup() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:-1 group-title=\"电影\",霸王别姬\nhttps://cdn.example/a.m3u8\n"
                + "#EXTINF:-1 group-title=\"直播\",CCTV-1\nhttps://cdn.example/live.m3u8\n"
                + "#EXTINF:-1 group-title=\"电视剧\",霸王别姬 花絮\nhttps://cdn.example/b.m3u8";
        List<VodM3uParser.Item> items = VodM3uParser.parse(m3u, "霸王别姬", 20);
        assertEquals(2, items.size());
        assertEquals("电影", items.get(0).category);
        assertEquals("霸王别姬", items.get(0).title);
    }

    @Test public void excludesExplicitLiveGroupsEvenWhenTitleMatches() {
        String m3u = "#EXTINF:-1 group-title=\"直播\",霸王别姬频道\nhttps://cdn.example/live.m3u8\n"
                + "#EXTINF:-1 group-title=\"电影\",霸王别姬\nhttps://cdn.example/movie.m3u8";
        List<VodM3uParser.Item> items = VodM3uParser.parse(m3u, "霸王别姬", 10);
        assertEquals(1, items.size());
        assertEquals("电影", items.get(0).category);
    }

    @Test public void titleMatchCanFindAnEntryWithoutVodGroup() {
        String m3u = "#EXTINF:-1,The Great Movie\nhttps://cdn.example/movie.mp4";
        List<VodM3uParser.Item> items = VodM3uParser.parse(m3u, "great movie", 10);
        assertEquals(1, items.size());
    }

    @Test public void rejectsInvalidUrlsAndDeduplicatesRepeatedPlaybackAddresses() {
        String m3u = "#EXTINF:-1 group-title=电影,影片A\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电影,影片A 副本\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电影,坏地址\nfile:///movie.mp4";
        List<VodM3uParser.Item> items = VodM3uParser.parse(m3u, "影片A", 10);
        assertEquals(1, items.size());
    }

    @Test public void enforcesResultLimitAndRejectsEmptyQuery() {
        String m3u = "#EXTINF:-1 group-title=电影,影片A\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电影,影片B\nhttps://cdn.example/b.mp4";
        assertEquals(1, VodM3uParser.parse(m3u, "影片", 1).size());
        assertTrue(VodM3uParser.parse(m3u, "", 10).isEmpty());
        assertTrue(VodM3uParser.parse(m3u, "影片", 0).isEmpty());
    }
    @Test public void browseReturnsOnlyKnownVodGroupsAndExcludesLiveEntries() {
        String m3u = "#EXTINF:-1 group-title=电影,影片A\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电视剧,剧集B\nhttps://cdn.example/b.m3u8\n"
                + "#EXTINF:-1 group-title=直播,新闻频道\nhttps://cdn.example/live.m3u8\n"
                + "#EXTINF:-1,没有分组\nhttps://cdn.example/unknown.mp4";
        List<VodM3uParser.Item> items = VodM3uParser.browse(m3u, 10);
        assertEquals(2, items.size());
        assertEquals("电影", items.get(0).category);
        assertEquals("电视剧", items.get(1).category);
    }

    @Test public void browseDeduplicatesUrlsAndHonoursResultLimit() {
        String m3u = "#EXTINF:-1 group-title=电影,影片A\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电影,影片A 副本\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电影,影片B\nhttps://cdn.example/b.mp4";
        assertEquals(1, VodM3uParser.browse(m3u, 1).size());
        assertEquals(2, VodM3uParser.browse(m3u, 10).size());
    }

    @Test public void browseFiltersGroupsAndPaginatesAfterDeduplication() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:-1 group-title=电影,电影A\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电影,电影A副本\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=电视剧,剧集A\nhttps://cdn.example/b.mp4\n"
                + "#EXTINF:-1 group-title=电影,电影B\nhttps://cdn.example/c.mp4";
        List<VodM3uParser.Item> first = VodM3uParser.browse(m3u, "电影", 0, 1);
        List<VodM3uParser.Item> second = VodM3uParser.browse(m3u, "电影", 1, 1);
        assertEquals(1, first.size());
        assertEquals("电影A", first.get(0).title);
        assertEquals(1, second.size());
        assertEquals("电影B", second.get(0).title);
        assertEquals(0, VodM3uParser.browse(m3u, "电视剧", 1, 1).size());
    }

    @Test public void searchesBeyondTheOldThreeThousandEntryCutoff() {
        StringBuilder m3u = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < 3005; i++) {
            String title = i == 3004 ? "目标电影" : "普通条目" + i;
            m3u.append("#EXTINF:-1 group-title=电影,").append(title).append('\n')
                    .append("https://cdn.example/").append(i).append(".mp4\n");
        }
        List<VodM3uParser.Item> items = VodM3uParser.parse(m3u.toString(), "目标电影", 10);
        assertEquals(1, items.size());
        assertEquals("目标电影", items.get(0).title);
    }

    @Test public void excludesTvgIdentifiedBroadcastChannelsFromMovieVOD() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:-1 tvg-id=\"CineClassic.us\" group-title=\"Movies\",Classic Cinema 24/7\n"
                + "https://cdn.example/live-classic.m3u8\n"
                + "#EXTINF:-1 group-title=\"Movies\",Public Domain Feature Film\n"
                + "https://cdn.example/feature-film.mp4";
        assertTrue(VodM3uParser.parse(m3u, "classic", 10).isEmpty());
        List<VodM3uParser.Item> items = VodM3uParser.browse(m3u, 10);
        assertEquals(1, items.size());
        assertEquals("Public Domain Feature Film", items.get(0).title);
    }

    @Test public void browseIncludesExplicitGenreGroupsWithoutMistakingThemForLiveChannels() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:-1 group-title=\"动作片\",动作影片A\nhttps://cdn.example/action.mp4\n"
                + "#EXTINF:-1 group-title=\"科幻片\",科幻影片B\nhttps://cdn.example/scifi.mp4\n"
                + "#EXTINF:-1 group-title=\"直播\",动作频道\nhttps://cdn.example/live.m3u8";
        List<VodM3uParser.Item> all = VodM3uParser.browse(m3u, 10);
        assertEquals(2, all.size());
        assertEquals(2, VodM3uParser.browse(m3u, "电影", 0, 10).size());
    }
    @Test public void browseIncludesBareChineseMovieGenreGroups() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:-1 group-title=\"动作\",动作影片A\nhttps://cdn.example/action.mp4\n"
                + "#EXTINF:-1 group-title=\"科幻\",科幻影片B\nhttps://cdn.example/scifi.mp4\n"
                + "#EXTINF:-1 group-title=\"新闻频道\",动作新闻频道\nhttps://cdn.example/news.m3u8";
        List<VodM3uParser.Item> all = VodM3uParser.browse(m3u, 10);
        assertEquals(2, all.size());
        assertEquals(2, VodM3uParser.browse(m3u, "电影", 0, 10).size());
    }


    @Test public void browseFindsVodEntriesAfterTwentyThousandLeadingLiveRows() {
        StringBuilder m3u = new StringBuilder("#EXTM3U\\n");
        for (int i = 0; i < 20005; i++) {
            m3u.append("#EXTINF:-1 group-title=\\\"直播\\\",频道").append(i).append('\\n')
                    .append("https://cdn.example/live/").append(i).append(".m3u8\\n");
        }
        m3u.append("#EXTINF:-1 group-title=\\\"电影\\\",末尾目标影片\\n")
                .append("https://cdn.example/target.mp4");
        List<VodM3uParser.Item> items = VodM3uParser.browse(m3u.toString(), 10);
        assertEquals(1, items.size());
        assertEquals("末尾目标影片", items.get(0).title);
    }

    @Test public void browseRecognizesEnglishProviderGroupsAndChineseCategoryTabs() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:-1 group-title=\"Movies\",Film A\nhttps://cdn.example/a.mp4\n"
                + "#EXTINF:-1 group-title=\"Action\",Film B\nhttps://cdn.example/b.mp4\n"
                + "#EXTINF:-1 group-title=\"TV Series\",Drama A\nhttps://cdn.example/c.mp4\n"
                + "#EXTINF:-1 group-title=\"Reality Show\",Variety A\nhttps://cdn.example/d.mp4\n"
                + "#EXTINF:-1 group-title=\"Documentary\",Doc A\nhttps://cdn.example/e.mp4\n"
                + "#EXTINF:-1 group-title=\"Anime\",Anime A\nhttps://cdn.example/f.mp4\n";
        assertEquals(6, VodM3uParser.browse(m3u, 20).size());
        assertEquals(2, VodM3uParser.browse(m3u, "电影", 0, 20).size());
        assertEquals(1, VodM3uParser.browse(m3u, "电视剧", 0, 20).size());
        assertEquals(1, VodM3uParser.browse(m3u, "综艺", 0, 20).size());
        assertEquals(1, VodM3uParser.browse(m3u, "纪录片", 0, 20).size());
        assertEquals(1, VodM3uParser.browse(m3u, "动漫", 0, 20).size());
    }


}
