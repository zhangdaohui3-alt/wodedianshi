package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class RegionCategoryPolicyTest {
    @Test public void doesNotTreatOrdinaryTvStationSuffixAsTaiwan() {
        assertFalse(RegionCategoryPolicy.isHongKongMacauTaiwan("福州电视台", "福建地方"));
        assertFalse(RegionCategoryPolicy.isHongKongMacauTaiwan("广东电视台", "广东"));
        assertFalse(RegionCategoryPolicy.isHongKongMacauTaiwan("四川电视台", "四川"));
    }

    @Test public void recognizesExplicitChineseRegions() {
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan("香港电台", ""));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan("澳门广播电视", ""));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan("臺灣公共電視", ""));
    }

    @Test public void recognizesRegionGroupsAndBoundedCodes() {
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan("TVB News", "Hong Kong"));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan("RTHK", "HK"));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan("PTS", "Taiwan"));
        assertFalse(RegionCategoryPolicy.isHongKongMacauTaiwan("Talk TV", "Local"));
    }

    @Test public void globalMasterIndexRoutesHmtChannelsToChina() {
        assertEquals("china", RegionCategoryPolicy.catalogueScope("RTHK", "Hong Kong", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("TDM", "MO", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("PTS", "Taiwan", "global"));
        assertEquals("global", RegionCategoryPolicy.catalogueScope("BBC News", "United Kingdom", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("CCTV-1", "News", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("湖南卫视", "Entertainment", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("Xiamen News", "Local", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("综合频道", "福建地方", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("深圳都市频道", "地方", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("襄阳新闻综合", "地方", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("喀什电视台", "地方", "global"));
        assertEquals("global", RegionCategoryPolicy.catalogueScope("台州新闻频道", "地方", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope("浙江台州新闻频道", "地方", "global"));
        assertEquals("custom", RegionCategoryPolicy.catalogueScope("自定义频道", "自建频道", "custom"));
    }

    @Test public void mainlandAggregatorGroupsKeepCountyStationsInChinaCatalogue() {
        assertEquals("china", RegionCategoryPolicy.catalogueScope(
                "上虞新闻综合", "中国大陆 · 新闻", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope(
                "固镇新闻", "中国大陆 · 新闻", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope(
                "旺苍新闻综合", "Mainland China · Local", "global"));
        assertEquals("global", RegionCategoryPolicy.catalogueScope(
                "BBC News", "International · News", "global"));
    }

    @Test public void globalFeedUsesEpgNameAndIdToRecognizeLocalStations() {
        assertEquals("china", RegionCategoryPolicy.catalogueScope(
                "新闻综合", "News", "福建福州新闻综合", "", "global"));
        assertEquals("china", RegionCategoryPolicy.catalogueScope(
                "HD Channel", "News", "", "Chengdu.News", "global"));
        assertEquals("global", RegionCategoryPolicy.catalogueScope(
                "News", "International", "", "BBCNews", "global"));
        assertEquals("custom", RegionCategoryPolicy.catalogueScope(
                "新闻综合", "News", "福建福州新闻综合", "", "custom"));
    }

    @Test public void explicitCountryMetadataIdentifiesOtherwiseUnresolvedStations() {
        assertEquals("china",RegionCategoryPolicy.catalogueScope("County News","China; Local","","","global"));
        assertEquals("china",RegionCategoryPolicy.catalogueScope("县新闻","中国","","","global"));
        assertEquals("china",RegionCategoryPolicy.catalogueScope("Unknown TV","News","","CountyNews.cn","global"));
        assertEquals("global",RegionCategoryPolicy.catalogueScope("Unknown TV","News","","CountyNews.cn.example","global"));
        assertEquals("global",RegionCategoryPolicy.catalogueScope("Unknown TV","News","","https://example.cn","global"));
        assertEquals("global",RegionCategoryPolicy.catalogueScope("Unknown TV","Chinatown","","","global"));
        assertEquals("custom",RegionCategoryPolicy.catalogueScope("Unknown TV","China","","CountyNews.cn","custom"));
    }

    @Test public void recognizesOnlyBoundedQualityQualifiedChineseEpgIds() {
        for(String quality:new String[]{"HD","SD","FHD","UHD","4K","8K","720p","1080i","1080p","2160p"})
            assertEquals("china",RegionCategoryPolicy.catalogueScope("County News","Local","","CountyNews.cn@"+quality,"global"));
        for(String invalid:new String[]{"CountyNews.cn@foreign","CountyNews.cn@HD.example","CountyNews.cn.example@HD","CountyNews.us@HD","https://example.cn@HD","CountyNews.cn@HD@SD"})
            assertEquals("global",RegionCategoryPolicy.catalogueScope("Unknown TV","News","",invalid,"global"));
        assertEquals("custom",RegionCategoryPolicy.catalogueScope("County News","Local","","CountyNews.cn@HD","custom"));
        assertEquals(0,ChinaDiscoveryCandidatePolicy.initialCoveragePriority(
            SourceDiscoveryFeedCatalog.MIXED_MAINLAND_FEED_INDEX,
            RegionCategoryPolicy.catalogueScope("County News","Local","","CountyNews.cn@HD","global"),
            "County News","Local","","CountyNews.cn@HD"));
    }

    @Test public void recognizesRegionalIdentityFromEpgMetadataAlone() {
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "Regional News", "News", "Taiwan Public Television", ""));
        assertEquals("台湾", RegionCategoryPolicy.subcategory(
                "Regional News", "News", "Taiwan Public Television", ""));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "Regional News", "News", "", "rthk.hk"));
        assertEquals("香港", RegionCategoryPolicy.subcategory(
                "Regional News", "News", "", "rthk.hk"));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "Regional News", "News", "", "tdm.mo"));
        assertEquals("澳门", RegionCategoryPolicy.subcategory(
                "Regional News", "News", "", "tdm.mo"));
        assertFalse(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "Fuzhou TV", "Fujian Local", "", "fuzhou.cn"));
    }


    @Test public void epgOnlyRegionalMetadataIsExcludedFromMainlandLocalDirectory() {
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "Regional News", "News", "香港公共電視", ""));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "Regional News", "News", "", "TDM.MO"));
        assertTrue(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "Regional News", "News", "台灣公共電視", ""));
        assertFalse(RegionCategoryPolicy.isHongKongMacauTaiwan(
                "福州新闻综合", "福建地方", "", ""));
    }

    @Test public void recognizesCtiChannelsFromNameOrEpgMetadata() {
        assertEquals("台湾", RegionCategoryPolicy.subcategory("中天新闻", "News"));
        assertEquals("台湾", RegionCategoryPolicy.subcategory(
                "Regional News", "YouTube Platform", "中天新闻", ""));
        assertEquals("台湾", RegionCategoryPolicy.subcategory("CTi News", "Entertainment"));
        assertEquals("台湾", RegionCategoryPolicy.subcategory(
                "CTi Variety", "Entertainment", "", "CTiVariety.tw@SD"));
        // Exercise the EPG ID as the sole Taiwan-broadcaster evidence. The
        // display name and group are deliberately generic.
        assertEquals("台湾", RegionCategoryPolicy.subcategory(
                "Regional News", "News", "", "cti.news.tw@HD"));
        assertEquals("台湾", RegionCategoryPolicy.subcategory(
                "Regional News", "News", "CTi News", ""));
        assertEquals("", RegionCategoryPolicy.subcategory(
                "Action News", "Entertainment", "", ""));
        assertEquals("china", RegionCategoryPolicy.catalogueScope(
                "Regional News", "News", "中天新闻", "", "global"));
    }

    @Test public void separatesHongKongMacauAndTaiwanSubcategories() {
        assertEquals("香港", RegionCategoryPolicy.subcategory("RTHK", "Hong Kong"));
        assertEquals("澳门", RegionCategoryPolicy.subcategory("TDM", "MO"));
        assertEquals("台湾", RegionCategoryPolicy.subcategory("PTS", "Taiwan"));
        assertEquals("港澳台", RegionCategoryPolicy.subcategory("区域综合频道", "港澳台"));
        assertEquals("", RegionCategoryPolicy.subcategory("福州电视台", "福建"));
    }
}
