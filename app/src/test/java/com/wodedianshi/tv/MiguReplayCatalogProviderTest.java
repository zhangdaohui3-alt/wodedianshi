package com.wodedianshi.tv;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class MiguReplayCatalogProviderTest {
    @Test public void parsesOnlyTheThreeMainlandTvCategoriesWithStableIds() {
        String json = "{\"body\":{\"liveList\":["
                + "{\"name\":\"体育\",\"vomsID\":\"sports\"},"
                + "{\"name\":\"央视\",\"vomsID\":\"cctv\"},"
                + "{\"name\":\"卫视\",\"vomsID\":\"satellite\"},"
                + "{\"name\":\"地方\",\"vomsID\":\"local\"},"
                + "{\"name\":\"央视\",\"vomsID\":\"duplicate\"},"
                + "{\"name\":\"热门\",\"vomsID\":\"hot\"}"
                + "]}}";
        List<MiguReplayCatalogProvider.Category> categories =
                MiguReplayCatalogProvider.parseCategories(json);
        assertEquals(3, categories.size());
        assertEquals("央视", categories.get(0).name);
        assertEquals("cctv", categories.get(0).vomsId);
        assertEquals("卫视", categories.get(1).name);
        assertEquals("地方", categories.get(2).name);
    }

    @Test public void rejectsMalformedCategoryCatalogue() {
        assertTrue(MiguReplayCatalogProvider.parseCategories("not-json").isEmpty());
        assertTrue(MiguReplayCatalogProvider.parseCategories("{\"body\":{}}").isEmpty());
        assertTrue(MiguReplayCatalogProvider.parseCategories(
                "{\"body\":{\"liveList\":[{\"name\":\"央视\",\"vomsID\":\"../bad\"}]}}")
                .isEmpty());
    }

    @Test public void parsesNumericProgramIdsAndDeduplicatesAcrossCategoryRows() {
        String json = "{\"body\":{\"dataList\":["
                + "{\"name\":\"CCTV-1综合\",\"pID\":608807420},"
                + "{\"name\":\"CCTV-1综合重复\",\"pID\":\"608807420\"},"
                + "{\"name\":\"湖南卫视\",\"pID\":\"923287211\"},"
                + "{\"name\":\"无效节目\",\"pID\":\"not-a-program-id\"},"
                + "{\"name\":\"空编号\",\"pID\":\"\"}"
                + "]}}";
        List<MiguReplayCatalogProvider.MiguChannel> channels =
                MiguReplayCatalogProvider.parseChannels(json, "央视");
        assertEquals(2, channels.size());
        assertEquals("CCTV-1综合", channels.get(0).name);
        assertEquals("608807420", channels.get(0).programId);
        assertEquals("央视", channels.get(0).category);
        assertEquals("湖南卫视", channels.get(1).name);
    }

    @Test public void rejectsMalformedOrUnstructuredChannelLists() {
        assertFalse(MiguReplayCatalogProvider.hasChannelArray("not-json"));
        assertFalse(MiguReplayCatalogProvider.hasChannelArray("{\"body\":{}}"));
        assertTrue(MiguReplayCatalogProvider.hasChannelArray("{\"body\":{\"dataList\":[]}}"));
        assertTrue(MiguReplayCatalogProvider.parseChannels("not-json", "央视").isEmpty());
        assertTrue(MiguReplayCatalogProvider.parseChannels("{\"body\":{}}", "央视").isEmpty());
        assertTrue(MiguReplayCatalogProvider.parseChannels(
                "{\"body\":{\"dataList\":[{\"name\":\"频道\",\"pID\":\"123\"}]}}", "")
                .isEmpty());
    }

    @Test public void exactNameNormalizationHandlesCctvAndQualitySuffixesWithoutPrefixCollisions() {
        assertEquals("cctv1", MiguReplayCatalogProvider.normalizeChannelName("CCTV-1 综合高清"));
        assertEquals("cctv10", MiguReplayCatalogProvider.normalizeChannelName("CCTV10科教"));
        assertEquals("cctv5+", MiguReplayCatalogProvider.normalizeChannelName("CCTV-5+体育赛事"));
        assertEquals("cctv4europe", MiguReplayCatalogProvider.normalizeChannelName("CCTV-4欧洲"));
        assertEquals("cctv4america", MiguReplayCatalogProvider.normalizeChannelName("CCTV4美洲"));
        assertEquals("湖南卫视", MiguReplayCatalogProvider.normalizeChannelName("湖南卫视高清"));
        assertNotEquals(MiguReplayCatalogProvider.normalizeChannelName("CCTV1"),
                MiguReplayCatalogProvider.normalizeChannelName("CCTV10"));
    }
}
