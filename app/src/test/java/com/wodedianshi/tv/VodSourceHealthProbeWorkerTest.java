package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.*;

public class VodSourceHealthProbeWorkerTest {
    @Test public void acceptsValidEmptyAndNonEmptyCmsJsonCataloguePages() {
        assertTrue(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.CMS_JSON,
                "{\"code\":1,\"list\":[]}"));
        assertTrue(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.CMS_JSON,
                "{\"data\":{\"list\":[{\"vod_id\":\"1\",\"vod_name\":\"测试影片\"}]}}"));
    }

    @Test public void rejectsHtmlAndUnknownJsonForCmsInsteadOfMarkingHealthy() {
        assertFalse(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.CMS_JSON,
                "<html>login</html>"));
        assertFalse(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.CMS_JSON,
                "{\"code\":0,\"msg\":\"暂不可用\"}"));
    }

    @Test public void acceptsXmlCatalogueButRejectsNonCatalogueXml() {
        String valid = "<?xml version=\"1.0\"?><rss><list page=\"1\" pagecount=\"1\" "
                + "recordcount=\"0\"></list></rss>";
        assertTrue(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.CMS_XML, valid));
        assertFalse(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.CMS_XML,
                "<html><body>login</body></html>"));
    }

    @Test public void acceptsT4ListAndRejectsHtmlOrUnrecognizedJson() {
        assertTrue(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.T4_HTTP,
                "{\"data\":{\"list\":[]}}"));
        assertFalse(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.T4_HTTP,
                "{\"code\":0,\"msg\":\"failed\"}"));
        assertFalse(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.T4_HTTP,
                "<html>blocked</html>"));
    }

    @Test public void acceptsM3uWithHttpEntriesAndRejectsLiveUnrelatedText() {
        assertTrue(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.M3U,
                "#EXTM3U\n#EXTINF:-1 group-title=\"电影\",测试影片\nhttps://media.example/movie.m3u8"));
        assertFalse(VodSourceHealthProbeWorker.isValidPayload(VodSourceDefinition.Kind.M3U,
                "#EXTM3U\n#EXTINF:-1,无地址\n"));
    }
}
