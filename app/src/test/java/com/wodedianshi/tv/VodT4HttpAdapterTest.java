package com.wodedianshi.tv;

import org.junit.Test;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class VodT4HttpAdapterTest {
    @Test public void homeCarriesFilterAndSourceExtension() {
        String url = VodT4HttpAdapter.buildHomeUrl(
                "https://t4.example/api?token=abc", "source-ext");
        assertEquals("https://t4.example/api?token=abc&filter=true&extend=source-ext", url);
    }

    @Test public void categoryUsesDetailAndBase64FilterExtension() throws Exception {
        String url = VodT4HttpAdapter.buildCategoryUrl(
                "https://t4.example/api?token=abc", "电影", "{\"class\":\"动作\"}", 2, "source-ext");
        assertTrue(url.contains("ac=detail"));
        assertTrue(url.contains("filter=true"));
        assertTrue(url.contains("&pg=2"));
        assertTrue(url.contains("extend=source-ext"));
        int extStart = url.indexOf("&ext=") + 5;
        int extEnd = url.indexOf("&", extStart);
        String encoded = url.substring(extStart, extEnd < 0 ? url.length() : extEnd);
        assertEquals("{\"class\":\"动作\"}", new String(
                java.util.Base64.getDecoder().decode(URLDecoder.decode(encoded, "UTF-8")),
                StandardCharsets.UTF_8));
    }

    @Test public void searchUsesDetailAndQuickFlag() {
        String url = VodT4HttpAdapter.buildSearchUrl(
                "https://t4.example/api?token=abc", "周星驰", false, "source-ext");
        assertTrue(url.contains("ac=detail"));
        assertTrue(url.contains("wd=%E5%91%A8%E6%98%9F%E9%A9%B0"));
        assertTrue(url.contains("quick=false"));
        assertTrue(url.contains("extend=source-ext"));
    }

    @Test public void pageParameterPreservesExistingRawQueryAndReplacesOldPage() {
        assertEquals("https://t4.example/api?token=a%2Fb&filter=true&pg=3",
                VodT4HttpAdapter.withPage(
                        "https://t4.example/api?token=a%2Fb&filter=true&pg=1", 3));
        assertTrue(VodT4HttpAdapter.withPage("https://t4.example/api?token=abc", 0)
                .endsWith("pg=1"));
    }

    @Test public void pageWindowHonorsCallerBudgetAndProviderPageCount() {
        assertEquals(1, VodT4HttpAdapter.boundedPageEnd(1, 1, 20));
        assertEquals(3, VodT4HttpAdapter.boundedPageEnd(1, 3, 20));
        assertEquals(2, VodT4HttpAdapter.boundedPageEnd(1, 3, 2));
        assertEquals(4, VodT4HttpAdapter.boundedPageEnd(4, 1, 20));
        assertEquals(3, VodT4HttpAdapter.boundedPageEnd(4, 3, 3));
        assertEquals(4, VodT4HttpAdapter.boundedPageEnd(4, 3, 4));
        assertEquals(Integer.MAX_VALUE,
                VodT4HttpAdapter.boundedPageEnd(Integer.MAX_VALUE, 3, Integer.MAX_VALUE));
    }

    @Test public void detailCarriesIdsAndSourceExtension() {
        assertEquals("https://t4.example/api?ac=detail&ids=123&extend=source-ext",
                VodT4HttpAdapter.buildDetailUrl("https://t4.example/api", "123", "source-ext"));
    }

    @Test public void playCarriesPlayFlagAndSourceExtension() {
        assertEquals("https://t4.example/api?token=abc&play=abc%24https%3A%2F%2Fcdn.example%2Fv.m3u8&flag=line1&extend=source-ext",
                VodT4HttpAdapter.buildPlayUrl("https://t4.example/api?token=abc",
                        "line1", "abc$https://cdn.example/v.m3u8", "source-ext"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonHttpEndpoints() {
        VodT4HttpAdapter.buildHomeUrl("file:///sdcard/t4.json", "");
    }
}
