package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class CmsVodApiParserTest {
    @Test public void parsesProviderCategoryIdsWithoutInventingThem() throws Exception {
        String json = "{\"data\":{\"class\":["
                + "{\"type_id\":\"17\",\"type_name\":\"国产电影\"},"
                + "{\"type_id\":\"29\",\"type_name\":\"电视剧\"},"
                + "{\"type_id\":\"17\",\"type_name\":\"重复分类\"},"
                + "{\"type_id\":\"\",\"type_name\":\"无ID分类\"}]}}";
        java.util.List<CmsVodApiParser.Category> categories = CmsVodApiParser.parseCategories(json);
        assertEquals(2, categories.size());
        assertEquals("17", categories.get(0).id);
        assertEquals("国产电影", categories.get(0).name);
        assertEquals("29", categories.get(1).id);
    }

    @Test public void resolvesExactAndUnambiguousMovieAlias() throws Exception {
        java.util.List<CmsVodApiParser.Category> categories =
                CmsVodApiParser.parseCategories("{\"class\":["
                        + "{\"type_id\":\"17\",\"type_name\":\"国产电影\"},"
                        + "{\"type_id\":\"29\",\"type_name\":\"电视剧\"}]}");
        assertEquals("17", CmsVodApiParser.findCategoryId(categories, "国产电影"));
        assertEquals("29", CmsVodApiParser.findCategoryId(categories, "电视剧"));
        assertEquals("17", CmsVodApiParser.findCategoryId(categories, "电影"));
        assertEquals("", CmsVodApiParser.findCategoryId(categories, "综艺"));
    }

    @Test public void resolvesBroadMovieCategoryToExplicitMovieSubcategoriesOnly() throws Exception {
        java.util.List<CmsVodApiParser.Category> categories =
                CmsVodApiParser.parseCategories("{\"class\":["
                        + "{\"type_id\":\"17\",\"type_name\":\"国产电影\"},"
                        + "{\"type_id\":\"18\",\"type_name\":\"港台电影\"},"
                        + "{\"type_id\":\"19\",\"type_name\":\"电影解说\"},"
                        + "{\"type_id\":\"29\",\"type_name\":\"电视剧\"},"
                        + "{\"type_id\":\"30\",\"type_name\":\"综艺\"}]}");
        assertEquals(java.util.Arrays.asList("17", "18"),
                CmsVodApiParser.findCategoryIds(categories, "电影"));
        assertEquals("", CmsVodApiParser.findCategoryId(categories, "电影"));
        assertEquals(java.util.Collections.singletonList("29"),
                CmsVodApiParser.findCategoryIds(categories, "电视剧"));
        assertTrue(CmsVodApiParser.findCategoryIds(categories, "综艺").size() == 1);
    }

    @Test public void matchesCategoryByDeclaredRecordTypeWhenProviderIdsAreMissing() {
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电影", "国产电影"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电视剧", "港台连续剧"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("综艺", "真人秀"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("纪录片", "纪实"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("动漫", "番剧"));
        assertFalse(CmsVodApiParser.matchesDisplayCategory("电影", "电视剧"));
        assertFalse(CmsVodApiParser.matchesDisplayCategory("综艺", "纪录片"));
    }

    @Test public void resolvesCommonChineseProviderCategoryAliases() throws Exception {
        java.util.List<CmsVodApiParser.Category> categories =
                CmsVodApiParser.parseCategories("{\"class\":["
                        + "{\"type_id\":\"31\",\"type_name\":\"国产剧\"},"
                        + "{\"type_id\":\"32\",\"type_name\":\"港台连续剧\"},"
                        + "{\"type_id\":\"41\",\"type_name\":\"真人秀\"},"
                        + "{\"type_id\":\"42\",\"type_name\":\"纪实\"},"
                        + "{\"type_id\":\"51\",\"type_name\":\"动画\"},"
                        + "{\"type_id\":\"52\",\"type_name\":\"番剧\"}]}");
        assertEquals(java.util.Arrays.asList("31", "32"),
                CmsVodApiParser.findCategoryIds(categories, "电视剧"));
        assertEquals(java.util.Collections.singletonList("41"),
                CmsVodApiParser.findCategoryIds(categories, "综艺"));
        assertEquals(java.util.Collections.singletonList("42"),
                CmsVodApiParser.findCategoryIds(categories, "纪录片"));
        assertEquals(java.util.Arrays.asList("51", "52"),
                CmsVodApiParser.findCategoryIds(categories, "动漫"));
    }

    @Test public void broadCategoriesIncludeExactParentAndMatchingChildren() throws Exception {
        java.util.List<CmsVodApiParser.Category> categories =
                CmsVodApiParser.parseCategories("{\"class\":["
                        + "{\"type_id\":\"0\",\"type_name\":\"电影\"},"
                        + "{\"type_id\":\"1\",\"type_name\":\"动作片\"},"
                        + "{\"type_id\":\"2\",\"type_name\":\"喜剧片\"},"
                        + "{\"type_id\":\"3\",\"type_name\":\"电视剧\"}]}");
        assertEquals(java.util.Arrays.asList("0", "1", "2"),
                CmsVodApiParser.findCategoryIds(categories, "电影"));
    }

    @Test public void broadMovieCategoryIncludesGenreSubcategoriesButNotExplanations() throws Exception {
        java.util.List<CmsVodApiParser.Category> categories =
                CmsVodApiParser.parseCategories("{\"class\":["
                        + "{\"type_id\":\"1\",\"type_name\":\"动作片\"},"
                        + "{\"type_id\":\"2\",\"type_name\":\"喜剧片\"},"
                        + "{\"type_id\":\"3\",\"type_name\":\"电影解说\"},"
                        + "{\"type_id\":\"4\",\"type_name\":\"纪录片\"}]}");
        assertEquals(java.util.Arrays.asList("1", "2"),
                CmsVodApiParser.findCategoryIds(categories, "电影"));
    }

    @Test public void parsesMacCmsListAndKeepsMetadataSeparateFromPlayback() throws Exception {
        String json = "{\"code\":1,\"page\":2,\"pagecount\":9,\"limit\":20,\"total\":173,"
                + "\"list\":[{\"vod_id\":\"501\",\"vod_name\":\"流浪地球2\","
                + "\"vod_pic\":\"https://img.example/poster.jpg\",\"vod_year\":\"2023\","
                + "\"vod_remarks\":\"HD\",\"vod_content\":\"科幻电影\","
                + "\"vod_play_from\":\"线路一$$$线路二\",\"vod_play_url\":\"正片$https://media.example/a.m3u8\"}]}";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(json);
        assertEquals(2, page.page);
        assertEquals(9, page.pageCount);
        assertEquals(173, page.total);
        assertEquals(1, page.items.size());
        CmsVodApiParser.Item item = page.items.get(0);
        assertEquals("流浪地球2", item.title);
        assertEquals("2023", item.year);
        assertTrue(item.hasPlayMetadata());
        VodPlaybackSourceParser.Result playback = item.parsePlaybackSources();
        assertEquals(1, playback.sources.size());
        assertEquals("线路一", playback.sources.get(0).name);
        assertEquals("正片", playback.sources.get(0).episodes.get(0).name);
    }

    @Test public void acceptsNestedDataListAndSkipsMalformedRows() throws Exception {
        String json = "{\"data\":{\"page\":1,\"pagecount\":3,\"total\":2,\"list\":["
                + "{\"id\":\"1\",\"name\":\"影片甲\"},{\"id\":\"2\"}]}}";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(json);
        assertEquals(1, page.items.size());
        assertEquals("影片甲", page.items.get(0).title);
        assertFalse(page.items.get(0).hasPlayMetadata());
    }

    @Test public void readsPaginationMetadataFromNestedResultObject() throws Exception {
        String json = "{\"result\":{\"page\":3,\"page_count\":12,\"limit\":24,\"total\":271,"
                + "\"list\":[{\"id\":\"9\",\"title\":\"测试影片\"}]}}";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(json);
        assertEquals(3, page.page);
        assertEquals(12, page.pageCount);
        assertEquals(24, page.limit);
        assertEquals(271, page.total);
        assertEquals(1, page.items.size());
    }


    @Test public void parsesChinaRegionAndLanguageMetadataForChinaFirstFiltering() throws Exception {
        String json = "{\"list\":["
                + "{\"vod_id\":\"1\",\"vod_name\":\"中国影片\",\"vod_area\":\"中国大陆\",\"vod_lang\":\"国语\"},"
                + "{\"vod_id\":\"2\",\"vod_name\":\"海外影片\",\"vod_area\":\"美国\",\"vod_lang\":\"英语\"},"
                + "{\"vod_id\":\"3\",\"vod_name\":\"日语影片\",\"vod_lang\":\"日语\"}]}";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(json);
        assertEquals("中国大陆", page.items.get(0).area);
        assertEquals("国语", page.items.get(0).language);
        assertEquals("美国", page.items.get(1).area);
        assertEquals("日语", page.items.get(2).language);
    }

    @Test public void emptyOrUnknownPayloadProducesEmptyPage() throws Exception {
        CmsVodApiParser.Page page = CmsVodApiParser.parse("{\"code\":0,\"msg\":\"暂不可用\"}");
        assertTrue(page.items.isEmpty());
    }
    @Test public void infersPageCountWhenCmsOnlyReportsTotalAndLimit() throws Exception {
        String json = "{\"total\":173,\"limit\":20,\"list\":["
                + "{\"id\":\"1\",\"title\":\"第一页影片\"}]}";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(json);
        assertEquals(9, page.pageCount);
        assertEquals(173, page.total);
        assertEquals(20, page.limit);
    }

    @Test public void explicitPageCountTakesPrecedenceOverInferredCount() throws Exception {
        String json = "{\"pagecount\":4,\"total\":173,\"limit\":20,\"list\":[]}";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(json);
        assertEquals(4, page.pageCount);
    }

    @Test public void pageCountInferenceHandlesInvalidAndVeryLargeValues() {
        assertEquals(1, CmsVodApiParser.inferPageCount(0, 20));
        assertEquals(1, CmsVodApiParser.inferPageCount(100, 0));
        assertEquals(2147483647, CmsVodApiParser.inferPageCount(Integer.MAX_VALUE, 1));
    }

    @Test public void matchesBareChineseMovieGenreClassNames() {
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电影", "动作"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电影", "科幻"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电影", "犯罪片"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电影", "欧美电影"));
        assertFalse(CmsVodApiParser.matchesDisplayCategory("电影", "纪录片"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电视剧", "国产剧"));
    }

    @Test public void broadMovieCategoryFindsProviderGenreIds() throws Exception {
        String json = "{\"class\":["
                + "{\"type_id\":\"1\",\"type_name\":\"动作\"},"
                + "{\"type_id\":\"2\",\"type_name\":\"科幻\"},"
                + "{\"type_id\":\"3\",\"type_name\":\"纪录片\"}]}";
        java.util.List<CmsVodApiParser.Category> categories = CmsVodApiParser.parseCategories(json);
        assertEquals(java.util.Arrays.asList("1", "2"),
                CmsVodApiParser.findCategoryIds(categories, "电影"));
    }

    @Test public void matchesEnglishProviderCategoriesForChineseDisplayTabs() throws Exception {
        java.util.List<CmsVodApiParser.Category> categories =
                CmsVodApiParser.parseCategories("{\"class\":["
                        + "{\"type_id\":\"1\",\"type_name\":\"Movies\"},"
                        + "{\"type_id\":\"2\",\"type_name\":\"Action\"},"
                        + "{\"type_id\":\"3\",\"type_name\":\"TV Series\"},"
                        + "{\"type_id\":\"4\",\"type_name\":\"Reality Show\"},"
                        + "{\"type_id\":\"5\",\"type_name\":\"Documentary\"},"
                        + "{\"type_id\":\"6\",\"type_name\":\"Anime\"}]}");
        assertEquals(java.util.Arrays.asList("1", "2"),
                CmsVodApiParser.findCategoryIds(categories, "电影"));
        assertEquals(java.util.Collections.singletonList("3"),
                CmsVodApiParser.findCategoryIds(categories, "电视剧"));
        assertEquals(java.util.Collections.singletonList("4"),
                CmsVodApiParser.findCategoryIds(categories, "综艺"));
        assertEquals(java.util.Collections.singletonList("5"),
                CmsVodApiParser.findCategoryIds(categories, "纪录片"));
        assertEquals(java.util.Collections.singletonList("6"),
                CmsVodApiParser.findCategoryIds(categories, "动漫"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电影", "Action"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("电视剧", "TV Series"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("综艺", "Reality Show"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("纪录片", "Documentary"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("动漫", "Anime"));
    }



    @Test public void resolvesChineseGenreAliasesForRealProviderCategories() throws Exception {
        java.util.List<CmsVodApiParser.Category> categories =
                CmsVodApiParser.parseCategories("{\"class\":["
                        + "{\"type_id\":\"11\",\"type_name\":\"动作\"},"
                        + "{\"type_id\":\"12\",\"type_name\":\"悬疑\"},"
                        + "{\"type_id\":\"13\",\"type_name\":\"科幻电影\"},"
                        + "{\"type_id\":\"14\",\"type_name\":\"真人秀\"}]}");
        assertEquals(java.util.Collections.singletonList("11"),
                CmsVodApiParser.findCategoryIds(categories, "动作片"));
        assertEquals(java.util.Collections.singletonList("12"),
                CmsVodApiParser.findCategoryIds(categories, "悬疑"));
        assertEquals(java.util.Collections.singletonList("13"),
                CmsVodApiParser.findCategoryIds(categories, "科幻"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("战争片", "War"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("犯罪", "Crime"));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("恐怖片", "Thriller"));
    }

    @Test public void matchesRegionAndQualityFiltersAgainstItemMetadata() throws Exception {
        CmsVodApiParser.Page page = CmsVodApiParser.parse("{\"list\":["
                + "{\"vod_id\":\"1\",\"vod_name\":\"香港经典电影 4K\","
                + "\"vod_area\":\"香港\",\"vod_lang\":\"粤语\","
                + "\"vod_remarks\":\"2160P UHD\",\"type_name\":\"电影\"},"
                + "{\"vod_id\":\"2\",\"vod_name\":\"台湾剧情片\","
                + "\"vod_area\":\"台湾\",\"vod_lang\":\"国语\","
                + "\"vod_remarks\":\"1080P\",\"type_name\":\"剧情\"}]}");
        CmsVodApiParser.Item hongKong = page.items.get(0);
        CmsVodApiParser.Item taiwan = page.items.get(1);
        assertTrue(CmsVodApiParser.matchesDisplayCategory("香港", hongKong));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("4K超清电影", hongKong));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("台湾", taiwan));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("华语经典", taiwan));
        assertTrue(CmsVodApiParser.matchesDisplayCategory("1080P高清电影", taiwan));
        assertFalse(CmsVodApiParser.matchesDisplayCategory("香港", taiwan));
    }
}
