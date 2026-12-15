package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodRegionPolicyTest {
    @Test public void acceptsChineseRegionsAndRejectsExplicitForeignRegions() {
        assertFalse(VodRegionPolicy.isExplicitlyForeign("中国大陆", "国语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("香港", "粤语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("台湾", "国语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("臺灣", "國語"));
        assertTrue(VodRegionPolicy.isExplicitlyForeign("美国", "英语"));
        assertTrue(VodRegionPolicy.isExplicitlyForeign("日本", "日语"));
    }

    @Test public void foreignMarkerWinsWhenMetadataIsMixed() {
        assertTrue(VodRegionPolicy.isExplicitlyForeign("中国/美国", "国语"));
        assertTrue(VodRegionPolicy.isExplicitlyForeign("", "中文/English"));
    }

    @Test public void languageCanRejectForeignRowsWhenAreaIsMissing() {
        assertTrue(VodRegionPolicy.isExplicitlyForeign("", "English"));
        assertTrue(VodRegionPolicy.isExplicitlyForeign("", "Japanese"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("", "普通话"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("", ""));
    }

    @Test public void m3uRowsRequireExplicitChineseGroupLabels() {
        assertTrue(VodRegionPolicy.isChineseM3uCategory("国产电影"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("华语电视剧"));
        assertFalse(VodRegionPolicy.isChineseM3uCategory("电影"));
        assertFalse(VodRegionPolicy.isChineseM3uCategory("Movies"));
        assertFalse(VodRegionPolicy.isChineseM3uCategory(""));
    }

    @Test public void unknownOrMissingOriginIsRetainedForCategoryFiltering() {
        assertFalse(VodRegionPolicy.isExplicitlyForeign("未知地区", ""));
    }
}
