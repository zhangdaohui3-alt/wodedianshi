package com.wodedianshi.tv;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VodSpiderCatalogueParserTest {
    @Test public void parsesHomeCategoriesAndCatalogueRows() throws Exception {
        String home = "{\"class\":[{\"type_id\":\"1\",\"type_name\":\"电影\"}]}";
        List<VodSpiderCatalogueParser.Category> categories =
                VodSpiderCatalogueParser.parseCategories(home);
        assertEquals(1, categories.size());
        assertEquals("1", categories.get(0).id);

        String page = "{\"list\":[{\"vod_id\":\"movie-7\",\"vod_name\":\"测试影片\","
                + "\"vod_pic\":\"https://img.example/poster.jpg\","
                + "\"vod_play_from\":\"线路A\",\"vod_play_url\":\"第一集$opaque-episode-1\"}]}";
        List<VodSpiderCatalogueParser.Item> items = VodSpiderCatalogueParser.parseItems(page);
        assertEquals(1, items.size());
        assertEquals("movie-7", items.get(0).id);
        assertEquals("测试影片", items.get(0).title);
        assertEquals("线路A", items.get(0).playFrom);
    }

    @Test public void parsesNestedDataAndResultEnvelopes() throws Exception {
        String home = "{\"code\":200,\"data\":{\"classes\":["
                + "{\"id\":\"2\",\"name\":\"电视剧\"}]}}";
        List<VodSpiderCatalogueParser.Category> categories =
                VodSpiderCatalogueParser.parseCategories(home);
        assertEquals(1, categories.size());
        assertEquals("电视剧", categories.get(0).name);

        String page = "{\"result\":{\"list\":["
                + "{\"id\":\"wrapped-9\",\"title\":\"封装影片\"}]}}";
        List<VodSpiderCatalogueParser.Item> items = VodSpiderCatalogueParser.parseItems(page);
        assertEquals(1, items.size());
        assertEquals("wrapped-9", items.get(0).id);
        assertEquals("封装影片", items.get(0).title);
    }

    @Test public void acceptsDirectDataArrayAndVodListAlias() throws Exception {
        String direct = "{\"data\":[{\"id\":\"array-1\",\"name\":\"数组影片\"}]}";
        assertEquals("array-1", VodSpiderCatalogueParser.parseItems(direct).get(0).id);

        String alias = "{\"data\":{\"vod_list\":["
                + "{\"vod_id\":\"alias-2\",\"vod_name\":\"别名影片\"}]}}";
        assertEquals("alias-2", VodSpiderCatalogueParser.parseItems(alias).get(0).id);
    }

    @Test public void preservesOpaqueSpiderEpisodeIdsInsteadOfTreatingThemAsMediaUrls() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路A$$$线路B",
                "第一集$episode-id-1#第二集$episode-id-2$$$正片$opaque-id-3");
        assertEquals(2, lines.size());
        assertEquals(2, lines.get(0).episodes.size());
        assertEquals("episode-id-1", lines.get(0).episodes.get(0).id);
        assertEquals("opaque-id-3", lines.get(1).episodes.get(0).id);
    }
}
