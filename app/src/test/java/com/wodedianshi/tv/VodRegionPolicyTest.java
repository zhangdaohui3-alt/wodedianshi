package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodRegionPolicyTest {
    @Test public void retainsChineseAndOverseasRegionsInBrowseCatalogue() {
        assertFalse(VodRegionPolicy.isExplicitlyForeign("中国大陆", "国语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("香港", "粤语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("美国", "英语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("日本", "日语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("中国/美国", "国语"));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("", "中文/English"));
    }

    @Test public void retainsUnknownOrMissingOriginInBrowseCatalogue() {
        assertFalse(VodRegionPolicy.isExplicitlyForeign("未知地区", ""));
        assertFalse(VodRegionPolicy.isExplicitlyForeign("", ""));
    }

    @Test public void globalM3uBrowseDoesNotDiscardOverseasGenericOrUnlabelledRows() {
        assertTrue(VodRegionPolicy.isChineseM3uCategory("国产电影"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("华语电视剧"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("欧美电影"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory("Movies"));
        assertTrue(VodRegionPolicy.isChineseM3uCategory(""));
    }

    @Test public void autoActivationRequiresChinaEvidenceRatherThanAnyCatalogueRow() {
        assertFalse(VodRegionPolicy.isNotVerifiedChina("中国大陆", ""));
        assertFalse(VodRegionPolicy.isNotVerifiedChina("", "国语"));
        assertFalse(VodRegionPolicy.isNotVerifiedChina("香港", "粤语"));
        assertTrue(VodRegionPolicy.isNotVerifiedChina("美国", "英语"));
        assertTrue(VodRegionPolicy.isNotVerifiedChina("日本", "日语"));
        assertTrue(VodRegionPolicy.isNotVerifiedChina("", ""));
        assertTrue(VodRegionPolicy.isNotVerifiedChina("未知地区", "English"));
    }

    @Test public void autoActivationRequiresChineseM3uGroupEvidence() {
        assertTrue(VodRegionPolicy.isChinaM3uEvidence("国产电影"));
        assertTrue(VodRegionPolicy.isChinaM3uEvidence("华语电视剧"));
        assertTrue(VodRegionPolicy.isChinaM3uEvidence("香港电影"));
        assertFalse(VodRegionPolicy.isChinaM3uEvidence("欧美电影"));
        assertFalse(VodRegionPolicy.isChinaM3uEvidence("Movies"));
        assertFalse(VodRegionPolicy.isChinaM3uEvidence(""));
    }
}
