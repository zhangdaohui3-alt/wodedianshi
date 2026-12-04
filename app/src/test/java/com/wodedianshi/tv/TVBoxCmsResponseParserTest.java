package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class TVBoxCmsResponseParserTest {
    @Test public void parsesJsonMetadataAndMultiplePlayLines() {
        String json = "{\"code\":1,\"page\":2,\"pagecount\":9,\"total\":81,"
                + "\"list\":[{\"vod_id\":\"v1\",\"vod_name\":\"测试影片\","
                + "\"vod_pic\":\"https://img.example/p.jpg\",\"vod_remarks\":\"高清\","
                + "\"type_name\":\"电影\",\"vod_play_from\":\"线路甲$$$线路乙\","
                + "\"vod_play_url\":\"正片$https://cdn.example/a.m3u8#备用$https://cdn.example/b.m3u8$$$"
                + "正片$https://other.example/movie.mp4\"}]}";
        TVBoxCmsResponseParser.Page page = TVBoxCmsResponseParser.parseJson(json);
        assertEquals(2, page.page);
        assertEquals(9, page.pageCount);
        assertEquals(81, page.total);
        assertEquals(1, page.videos.size());
        TVBoxCmsResponseParser.Video video = page.videos.get(0);
        assertEquals("测试影片", video.title);
        assertEquals("电影", video.category);
        assertEquals(2, video.playLines.size());
        assertEquals(2, video.playLines.get(0).episodes.size());
        assertEquals("线路乙", video.playLines.get(1).name);
        assertTrue(video.hasPlaybackCandidate());
    }

    @Test public void supportsNestedJsonDataAndFiltersMetadataOnlyPlayback() {
        String json = "{\"data\":{\"page\":1,\"list\":["
                + "{\"id\":2,\"name\":\"只有元数据\",\"playUrl\":\"meta:item-2\"},"
                + "{\"id\":3,\"name\":\"可播放候选\",\"playUrl\":\"正片$https://cdn.example/v.mp4\"}]}}";
        TVBoxCmsResponseParser.Page page = TVBoxCmsResponseParser.parseJson(json);
        assertEquals(2, page.videos.size());
        assertFalse(page.videos.get(0).hasPlaybackCandidate());
        assertTrue(page.videos.get(1).hasPlaybackCandidate());
    }

    @Test public void parsesCommonMacCmsXmlAndRejectsExternalEntities() {
        String xml = "<rss><list page=\"1\"><video>"
                + "<vod_id>9</vod_id><vod_name>XML影片</vod_name>"
                + "<vod_pic>https://img.example/9.jpg</vod_pic>"
                + "<vod_play_from>线路一</vod_play_from>"
                + "<vod_play_url>正片$https://cdn.example/9.m3u8</vod_play_url>"
                + "</video></list><page>1</page><pagecount>3</pagecount><total>20</total></rss>";
        TVBoxCmsResponseParser.Page page = TVBoxCmsResponseParser.parseXml(xml);
        assertEquals(3, page.pageCount);
        assertEquals(20, page.total);
        assertEquals("XML影片", page.videos.get(0).title);
        assertTrue(page.videos.get(0).hasPlaybackCandidate());

        String unsafe = "<!DOCTYPE x [<!ENTITY ext SYSTEM \"file:///etc/passwd\">]>"
                + "<rss><list><video><vod_name>&ext;</vod_name></video></list></rss>";
        try {
            TVBoxCmsResponseParser.parseXml(unsafe);
            fail("DOCTYPE must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("unsafe"));
        }
    }

    @Test public void malformedJsonAndMissingListFailClearly() {
        try {
            TVBoxCmsResponseParser.parseJson("{bad");
            fail("expected malformed JSON");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Malformed"));
        }
        try {
            TVBoxCmsResponseParser.parseJson("{\"code\":1}");
            fail("expected missing list");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("no video list"));
        }
    }
}
