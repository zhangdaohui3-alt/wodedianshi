package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.*;

public class LocalStationDirectoryPolicyTest {
    @Test public void classifiesProvinceAndCityFromChineseStationMetadata() {
        LocalStationDirectoryPolicy.Classification result =
                LocalStationDirectoryPolicy.classify("深圳都市频道", "", "", "广东地方台");
        assertTrue(result.isResolved());
        assertEquals("广东", result.province);
        assertEquals("深圳", result.city);
        assertEquals("local:广东|深圳|深圳都市频道", result.identity);
    }

    @Test public void englishDisplayUsesChineseEpgLabelWhenAvailable() {
        LocalStationDirectoryPolicy.Classification result =
                LocalStationDirectoryPolicy.classify("Shenzhen Metro HD", "深圳都市频道",
                        "FJTV.SHENZHEN.METRO", "广东");
        assertEquals("广东", result.province);
        assertEquals("深圳", result.city);
        assertEquals("local:广东|深圳|深圳都市频道", result.identity);
    }

    @Test public void genericGenreDoesNotBecomeCrossFeedIdentity() {
        assertEquals("", LocalStationDirectoryPolicy.identity(
                "新闻综合", "新闻综合", "", "广东 深圳"));
    }

    @Test public void conflictingProvinceEvidenceIsNotMerged() {
        assertEquals("", LocalStationDirectoryPolicy.identity(
                "深圳新闻频道", "厦门新闻频道", "", "广东 福建"));
    }

    @Test public void sharedCityPinyinWithoutProvinceIsNotGuessed() {
        assertEquals("", LocalStationDirectoryPolicy.identity(
                "Fuzhou News", "", "local.fuzhou.news", ""));
    }

    @Test public void qualityAndLiveSuffixesDoNotCreateDifferentStationIds() {
        String hd = LocalStationDirectoryPolicy.identity(
                "深圳都市频道 高清", "深圳都市频道", "station.shenzhen.metro", "广东 深圳");
        String sd = LocalStationDirectoryPolicy.identity(
                "深圳都市频道 标清", "深圳都市频道", "station.shenzhen.metro", "广东 深圳");
        assertEquals(hd, sd);
    }

    @Test public void emptyOrMissingMetadataIsSafe() {
        assertEquals("", LocalStationDirectoryPolicy.identity(null, null, null, null));
        assertFalse(LocalStationDirectoryPolicy.classify("", "", "", "").isResolved());
    }
}
