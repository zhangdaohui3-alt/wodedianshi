package com.wodedianshi.tv;

import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class TvBoxCmsApiAdapterTest {
    @Test public void buildsCommonCmsListSearchAndDetailEndpoints() {
        String api="https://catalog.example";
        assertEquals("https://catalog.example/provide/vod/?ac=list&pg=1&pagesize=20",
                TvBoxCmsApiAdapter.buildListUrl(api,0,20));
        assertTrue(TvBoxCmsApiAdapter.buildSearchUrl(api,"霸王别姬",2,999)
                .contains("ac=videolist&pg=2&pagesize=100&wd=%E9%9C%B8%E7%8E%8B%E5%88%AB%E5%A7%AC"));
        assertTrue(TvBoxCmsApiAdapter.buildDetailUrl(api,"123")
                .contains("ac=detail&pg=1&pagesize=1&ids=123"));
    }

    @Test public void doesNotDuplicateProvideVodPath() {
        assertEquals("https://catalog.example/api.php/provide/vod/?ac=list&pg=1&pagesize=10",
                TvBoxCmsApiAdapter.buildListUrl(
                        "https://catalog.example/api.php/provide/vod",1,10));
    }

    @Test public void rejectsUnsafeApiAndEmptySearch() {
        try { TvBoxCmsApiAdapter.buildListUrl("javascript:alert(1)",1,10); fail(); }
        catch(IllegalArgumentException expected) {}
        try { TvBoxCmsApiAdapter.buildSearchUrl("https://a.example","","1".length(),10); fail(); }
        catch(IllegalArgumentException expected) {}
    }

    @Test public void preservesAuthenticationQueryParametersOnCmsEndpoints() {
        String api="https://catalog.example/api.php?token=a%2Fb&tenant=cn";
        String list=TvBoxCmsApiAdapter.buildListUrl(api,2,20);
        assertTrue(list.contains("?token=a%2Fb&tenant=cn&ac=list&pg=2&pagesize=20"));
        String search=TvBoxCmsApiAdapter.buildSearchUrl(
                "https://catalog.example/api.php?key=secret&wd=stale&pg=99","霸王别姬",3,10);
        assertTrue(search.contains("?key=secret&ac=videolist&pg=3&pagesize=10&wd="));
        assertFalse(search.contains("wd=stale"));
        assertFalse(search.contains("pg=99"));
        String detail=TvBoxCmsApiAdapter.buildDetailUrl(
                "https://catalog.example/api.php?token=secret&ids=old","new-id");
        assertTrue(detail.contains("?token=secret&ac=detail&pg=1&pagesize=1&ids=new-id"));
        assertFalse(detail.contains("ids=old"));
    }

    @Test public void parsesMacCmsStyleListAndPlaybackLines() {
        String json="{\"code\":1,\"list\":[{"
                + "\"vod_id\":\"42\",\"vod_name\":\"霸王别姬\","
                + "\"vod_pic\":\"https://img.example/poster.jpg\","
                + "\"vod_year\":\"1993\",\"vod_area\":\"中国香港\","
                + "\"type_name\":\"剧情\",\"vod_content\":\"简介\","
                + "\"vod_play_from\":\"线路一$$$线路二\","
                + "\"vod_play_url\":\"正片$https://v.example/a.m3u8#花絮$javascript:bad"
                + "$$$正片$https://v.example/b.mp4\"}]}";
        List<TvBoxCmsApiAdapter.VodItem> items=TvBoxCmsApiAdapter.parseResponse(json);
        assertEquals(1,items.size());
        TvBoxCmsApiAdapter.VodItem item=items.get(0);
        assertEquals("霸王别姬",item.name);
        assertEquals("1993",item.year);
        assertEquals(2,item.playLines.size());
        assertEquals(1,item.playLines.get(0).episodes.size());
        assertEquals("正片",item.playLines.get(0).episodes.get(0).name);
        assertEquals("线路二",item.playLines.get(1).sourceName);
    }

    @Test public void parsesNestedDataListAndAlternativeFieldNames() {
        String json="{\"data\":{\"list\":[{\"id\":\"7\",\"name\":\"电影A\","
                + "\"pic\":\"https://img.example/a.jpg\",\"remarks\":\"高清\"}]}}";
        List<TvBoxCmsApiAdapter.VodItem> items=TvBoxCmsApiAdapter.parseResponse(json);
        assertEquals(1,items.size());
        assertEquals("7",items.get(0).id);
        assertEquals("电影A",items.get(0).name);
        assertEquals("高清",items.get(0).remarks);
    }

    @Test public void skipsMalformedRowsAndNonHttpPlaybackTargets() {
        String json="{\"list\":[{},"
                + "{\"vod_id\":\"1\",\"vod_name\":\"有效\","
                + "\"vod_play_from\":\"线路\","
                + "\"vod_play_url\":\"坏地址$javascript:alert(1)#本地$file:///tmp/a\"}]}";
        List<TvBoxCmsApiAdapter.VodItem> items=TvBoxCmsApiAdapter.parseResponse(json);
        assertEquals(1,items.size());
        assertTrue(items.get(0).playLines.isEmpty());
    }

    @Test public void handlesMalformedOversizedAndEmptyPayloads() {
        assertTrue(TvBoxCmsApiAdapter.parseResponse("not json").isEmpty());
        assertTrue(TvBoxCmsApiAdapter.parseResponse("").isEmpty());
        assertTrue(TvBoxCmsApiAdapter.parseResponse(
                new String(new char[4*1024*1024+1])).isEmpty());
    }
}
