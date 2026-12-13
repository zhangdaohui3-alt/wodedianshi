package com.wodedianshi.tv;

import org.junit.Test;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import static org.junit.Assert.*;

public class VodT4HttpAdapterTest {
    @Test public void homeRequestPreservesExistingQueryAndAddsFilter() {
        assertEquals("https://t4.example/api?token=abc&filter=true",
                VodT4HttpAdapter.buildHomeUrl("https://t4.example/api?token=abc&filter=false"));
    }

    @Test public void categoryRequestBase64EncodesExtensionAndKeepsPage() throws Exception {
        String url = VodT4HttpAdapter.buildCategoryUrl(
                "https://t4.example/api?token=abc", "电影", "{\"class\":\"动作\"}", 2);
        assertTrue(url.startsWith("https://t4.example/api?token=abc&ac=videolist&t="));
        assertTrue(url.contains("&pg=2"));
        String encoded = url.substring(url.indexOf("&ext=") + 5, url.indexOf("&pg="));
        assertEquals("{\"class\":\"动作\"}", new String(
                Base64.getDecoder().decode(URLDecoder.decode(encoded, "UTF-8")),
                StandardCharsets.UTF_8));
    }

    @Test public void searchAndDetailRequestsUseExpectedHttpParameters() {
        assertTrue(VodT4HttpAdapter.buildSearchUrl(
                "https://t4.example/api?token=abc", "周星驰", 3).contains("wd=%E5%91%A8%E6%98%9F%E9%A9%B0&pg=3"));
        assertTrue(VodT4HttpAdapter.buildDetailUrl(
                "https://t4.example/api", "123").endsWith("ac=detail&ids=123"));
    }

    @Test public void playRequestCarriesPlayAndFlagWithoutReplacingOtherParameters() {
        assertEquals("https://t4.example/api?token=abc&play=abc%24https%3A%2F%2Fcdn.example%2Fv.m3u8&flag=line1",
                VodT4HttpAdapter.buildPlayUrl(
                        "https://t4.example/api?token=abc", "line1",
                        "abc$https://cdn.example/v.m3u8"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonHttpEndpoints() {
        VodT4HttpAdapter.buildHomeUrl("file:///sdcard/t4.json");
    }
}
