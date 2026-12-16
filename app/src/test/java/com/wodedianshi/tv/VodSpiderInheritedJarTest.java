package com.wodedianshi.tv;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VodSpiderInheritedJarTest {
    @Test public void inheritsTopLevelCatVodSpiderJarForCspSite() {
        String config = "{\"spider\":\"https://cdn.example/spider.jar;md5;abc123\","
                + "\"sites\":[{\"key\":\"demo\",\"name\":\"Demo\","
                + "\"type\":3,\"api\":\"csp_Demo\",\"ext\":{\"token\":\"x\"}}]}";

        List<VodSpiderSiteConfig> sites = VodSourceImportParser.parseSpiderSites(config);

        assertEquals(1, sites.size());
        assertEquals("https://cdn.example/spider.jar;md5;abc123", sites.get(0).jar);
        assertEquals("csp_Demo", sites.get(0).api);
        assertEquals("{\"token\":\"x\"}", sites.get(0).ext);
    }

    @Test public void siteJarOverridesTopLevelDefault() {
        String config = "{\"spider\":\"https://cdn.example/default.jar\","
                + "\"sites\":[{\"key\":\"demo\",\"name\":\"Demo\","
                + "\"type\":3,\"api\":\"csp_Demo\","
                + "\"jar\":\"./jar/custom.jar\"}]}";

        List<VodSpiderSiteConfig> sites = VodSourceImportParser.parseSpiderSites(config);

        assertEquals(1, sites.size());
        assertEquals("./jar/custom.jar", sites.get(0).jar);
    }

    @Test public void rejectsNonSpiderSiteEvenWhenTopLevelJarExists() {
        String config = "{\"spider\":\"https://cdn.example/spider.jar\","
                + "\"sites\":[{\"key\":\"cms\",\"name\":\"CMS\","
                + "\"type\":1,\"api\":\"https://cms.example/api.php/provide/vod\"}]}";

        assertTrue(VodSourceImportParser.parseSpiderSites(config).isEmpty());
    }
}
