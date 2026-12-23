package com.wodedianshi.tv.yingshicang;

import org.junit.Test;

import static org.junit.Assert.*;

public class CatalogFetchTest {
    @Test public void parsesBothUpstreamCatalogKeysAndAliases() {
        Catalog.Listing listing=CatalogFetch.parse("https://example.test/index.json",
                "{\"storeHouse\":[{\"sourceName\":\"影视仓\",\"sourceUrl\":\"stores/a.json\"}],"
                        + "\"urls\":[{\"name\":\"直连配置\",\"url\":\"https://example.test/direct.json\"}]}");
        assertTrue(listing.isCatalog());
        assertEquals(1,listing.stores().size());
        assertEquals("影视仓",listing.stores().get(0).name());
        assertEquals("https://example.test/stores/a.json",listing.stores().get(0).url());
        assertEquals(1,listing.lines().size());
        assertEquals("直连配置",listing.lines().get(0).name());
    }

    @Test public void rejectsNonObjectAndInvalidJson() {
        try {
            CatalogFetch.parse("https://example.test/index.json","not json");
            fail("invalid JSON must be rejected");
        } catch (IllegalArgumentException expected) {
            assertEquals("不是有效的配置",expected.getMessage());
        }
        try {
            CatalogFetch.parse("https://example.test/index.json","[]");
            fail("non-object JSON must be rejected");
        } catch (IllegalArgumentException expected) {
            assertEquals("不是有效的配置",expected.getMessage());
        }
    }

    @Test public void preservesUpstreamRefusalMessageWithoutLeakingUrls() {
        try {
            CatalogFetch.parse("https://example.test/index.json","{\"msg\":\"暂不可用\"}");
            fail("refusal must be rejected");
        } catch (IllegalArgumentException expected) {
            assertEquals("暂不可用",expected.getMessage());
        }
        assertEquals("连接失败",CatalogFetch.message(new Exception()));
        assertEquals("读取失败",CatalogFetch.message(new Exception("https://secret.test/path")));
    }
}
