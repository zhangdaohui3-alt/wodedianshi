package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodRegionPolicyTest {
    @Test public void acceptsChineseRegionsAndRejectsExplicitForeignRegions() {
        assertFalse(VodRegionPolicy.isNotVerifiedChina("中国大陆", "国语"));
        assertFalse(VodRegionPolicy.isClearlyForeign("香港", "粤语"));
        assertFalse(VodRegionPolicy.isClearlyForeign("台湾", "国语"));
        assertFalse(VodRegionPolicy.isClearlyForeign("臺灣", "國語"));
        assertTrue(VodRegionPolicy.isClearlyForeign("美国", "英语"));
        assertTrue(VodRegionPolicy.isClearlyForeign("日本", "日语"));
    }

    @Test public void foreignMarkerWinsWhenMetadataIsMixed() {
        assertTrue(VodRegionPolicy.isClearlyForeign("中国/美国", "国语"));
        assertTrue(VodRegionPolicy.isClearlyForeign("", "中文/English"));
    }

    @Test public void languageCanRejectForeignRowsWhenAreaIsMissing() {
        assertTrue(VodRegionPolicy.isClearlyForeign("", "English"));
        assertTrue(VodRegionPolicy.isClearlyForeign("", "Japanese"));
        assertFalse(VodRegionPolicy.isClearlyForeign("", "普通话"));
        assertFalse(VodRegionPolicy.isClearlyForeign("", ""));
    }

    @Test public void m3uRowsRequireExplicitChineseGroupLabels() {
        assertTrue(VodRegionPolicy.isChineseM3uCategory("国产电影"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("华语电视剧"));
        assertFalse(VodRegionPolicy.isChineseM3uCategory("电影"));
        assertFalse(VodRegionPolicy.isChineseM3uCategory("Movies"));
        assertFalse(VodRegionPolicy.isChineseM3uCategory(""));
    }

    @Test public void unknownPopulatedAreaFailsClosed() {
        assertTrue(VodRegionPolicy.isClearlyForeign("未知地区", ""));
    }
}
