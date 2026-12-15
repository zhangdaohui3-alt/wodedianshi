package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.*;

public class VodSourceAutoActivationWorkerTest {
    @Test public void cmsJsonRequiresChineseEvidenceAndPlayableEpisode() {
        String playable = "{\\\"list\\\":[{\\\"vod_id\\\":\\\"1\\\",\\\"vod_name\\\":\\\"测试影片\\\","
                + "\\\"vod_area\\\":\\\"中国大陆\\\",\\\"vod_lang\\\":\\\"国语\\\","
                + "\\\"vod_play_from\\\":\\\"线路一\\\","
                + "\\\"vod_play_url\\\":\\\"第1集$https://media.example/1.m3u8\\\"}]}";
        assertTrue(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.CMS_JSON, playable));
        assertFalse(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.CMS_JSON, "{\\\"list\\\":[]}"));
    }

    @Test public void rejectsForeignOrMetadataOnlyCmsRecords() {
        String foreign = "{\\\"list\\\":[{\\\"vod_id\\\":\\\"1\\\",\\\"vod_name\\\":\\\"测试\\\","
                + "\\\"vod_area\\\":\\\"美国\\\",\\\"vod_lang\\\":\\\"英语\\\","
                + "\\\"vod_play_from\\\":\\\"线路一\\\","
                + "\\\"vod_play_url\\\":\\\"第1集$https://media.example/1.m3u8\\\"}]}";
        String metadataOnly = "{\\\"list\\\":[{\\\"vod_id\\\":\\\"1\\\",\\\"vod_name\\\":\\\"测试\\\","
                + "\\\"vod_area\\\":\\\"中国大陆\\\",\\\"vod_lang\\\":\\\"国语\\\","
                + "\\\"vod_content\\\":\\\"只有简介\\\"}]}";
        assertFalse(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.CMS_JSON, foreign));
        assertFalse(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.CMS_JSON, metadataOnly));
    }

    @Test public void xmlAndT4RequireChineseEpisodeRoutes() {
        String xml = "<rss><list><video><id>1</id><name>测试影片</name>"
                + "<area>中国大陆</area><lang>国语</lang>"
                + "<dl><dd flag=\\\"线路一\\\">第1集$https://media.example/1.m3u8</dd></dl>"
                + "</video></list></rss>";
        String t4 = "{\\\"list\\\":[{\\\"vod_id\\\":\\\"1\\\",\\\"vod_name\\\":\\\"测试剧集\\\","
                + "\\\"vod_area\\\":\\\"中国大陆\\\",\\\"vod_lang\\\":\\\"国语\\\","
                + "\\\"vod_play_from\\\":\\\"线路一\\\",\\\"vod_play_url\\\":\\\"第1集$episode-id\\\"}]}";
        assertTrue(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.CMS_XML, xml));
        assertTrue(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.T4_HTTP, t4));
    }

    @Test public void m3uRequiresExplicitChineseGroupAndDirectRoute() {
        String china = "#EXTM3U\\n#EXTINF:-1 group-title=\\\"中国电影\\\",测试影片\\nhttps://media.example/1.m3u8";
        String unknown = "#EXTM3U\\n#EXTINF:-1 group-title=\\\"电影\\\",测试影片\\nhttps://media.example/1.m3u8";
        assertTrue(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.M3U, china));
        assertFalse(VodSourceAutoActivationWorker.hasChinaPlayablePayload(
                VodSourceDefinition.Kind.M3U, unknown));
    }
}
