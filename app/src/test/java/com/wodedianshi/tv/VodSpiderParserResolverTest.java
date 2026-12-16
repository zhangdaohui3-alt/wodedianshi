package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class VodSpiderParserResolverTest {
    @Test public void appendsEncodedMediaUrlToCatVodJxTemplate() throws Exception {
        String result = VodSpiderParserResolver.buildRequestUrl(
                "https://parser.example/api?url=",
                "https://vip.example/watch?id=1&name=中文");
        assertEquals("https://parser.example/api?url=https%3A%2F%2Fvip.example%2Fwatch%3Fid%3D1%26name%3D%E4%B8%AD%E6%96%87", result);
    }

    @Test public void supportsUrlPlaceholderAndAddsMissingQueryParameter() throws Exception {
        assertEquals("https://parser.example/resolve/https%3A%2F%2Fvip.example%2Fwatch",
                VodSpiderParserResolver.buildRequestUrl(
                        "https://parser.example/resolve/{url}", "https://vip.example/watch"));
        assertEquals("https://parser.example/api?token=x&url=https%3A%2F%2Fvip.example%2Fwatch",
                VodSpiderParserResolver.buildRequestUrl(
                        "https://parser.example/api?token=x", "https://vip.example/watch"));
        assertEquals("https://parser.example/resolve?u=https%3A%2F%2Fvip.example%2Fwatch",
                VodSpiderParserResolver.buildRequestUrl(
                        "https://parser.example/resolve?u=%s", "https://vip.example/watch"));
    }

    @Test public void acceptsPlainTextAndJsonMediaResponses() throws Exception {
        VodSpiderParserResolver.Resolved plain = VodSpiderParserResolver.parseResponse(
                "https://media.example/video.m3u8");
        assertNotNull(plain);
        assertEquals("https://media.example/video.m3u8", plain.url);

        VodSpiderParserResolver.Resolved json = VodSpiderParserResolver.parseResponse(
                "{\"code\":0,\"data\":{\"url\":\"https://media.example/video.m3u8\","
                        + "\"header\":{\"Referer\":\"https://source.example/\"}}}");
        assertNotNull(json);
        assertEquals("https://media.example/video.m3u8", json.url);
        assertEquals("https://source.example/", json.headers.get("Referer"));
    }

    @Test public void rejectsHtmlParserPagesThatNeedWebViewSniffing() throws Exception {
        assertNull(VodSpiderParserResolver.parseResponse(
                "<html><script>player('https://media.example/video.m3u8')</script></html>"));
    }

    @Test public void rejectsNonHttpParserTemplates() throws Exception {
        try {
            VodSpiderParserResolver.buildRequestUrl("file:///tmp/parser", "https://vip.example/watch");
            throw new AssertionError("non HTTP parser endpoint must be rejected");
        } catch (IllegalArgumentException expected) { }
    }
}