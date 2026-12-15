package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodRegionPolicyTest {
    @Test public void retainsChineseAndOverseasRegions() {
        assertFalse(VodRegionPolicy.isExplicitlyForeign("中国大陆", "国语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("香港", "粤语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("美国", "英语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("日本", "日语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("中国/美国", "国语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("", "中文/English"));
    }

    @Test public void retainsUnknownOrMissingOrigin() {
        assertFalse(VodRegionPolicy.isExplicitlyForeign("未知地区", ""));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("", ""));
    }

    @Test public void retainsChineseOverseasGenericAndUnlabelledM3uRows() {
        assertTrue(VodRegionPolicy.isChineseM3uCategory("国产电影"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("华语电视剧"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("欧美电影"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("Movies"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory(""));
    }
}
