package com.wodedianshi.tv;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class TvBoxConfigParserTest {
    @Test public void parsesCmsSpiderAndLiveWithoutExecutingPlugins() {
        String json="{\"spider\":\"https://example.org/spider.jar\","
                +"\"sites\":["
                +"{\"key\":\"xml\",\"name\":\"CMS XML\",\"type\":0,\"api\":\"https://a.example/api\",\"searchable\":1},"
                +"{\"key\":\"json\",\"name\":\"CMS JSON\",\"type\":1,\"api\":\"https://b.example/api\",\"searchable\":1},"
                +"{\"key\":\"spider\",\"name\":\"Spider\",\"type\":3,\"api\":\"csp_Demo\",\"searchable\":1}],"
                +"\"lives\":[{\"group\":\"央视\",\"channels\":[{\"name\":\"CCTV-1\",\"urls\":[\"https://live.example/cctv1.m3u8\"]}]}]}";
        TvBoxConfigParser.Config config=TvBoxConfigParser.parse(json);
        assertEquals(3,config.sites.size());
        assertEquals(2,config.searchableSiteCount());
        assertEquals(TvBoxConfigParser.Capability.CMS_XML,config.sites.get(0).capability);
        assertEquals(TvBoxConfigParser.Capability.CMS_JSON,config.sites.get(1).capability);
        assertEquals(TvBoxConfigParser.Capability.SPIDER_ENGINE_REQUIRED,config.sites.get(2).capability);
        assertEquals("https://example.org/spider.jar",config.sites.get(2).jar);
        assertEquals(1,config.spiderEngineRequiredSites);
        assertEquals("CCTV-1",config.lives.get(0).channels.get(0).name);
    }

    @Test public void scriptAndT4SitesAreNeverCountedAsNativeCmsCalls() {
        String json="{\\"spider\\":\\"https://example.org/spider.jar\\","
                +"\\"sites\\":["
                +"{\\"key\\":\\"spider\\",\\"type\\":3,\\"api\\":\\"csp_Demo\\",\\"searchable\\":1},"
                +"{\\"key\\":\\"t4\\",\\"type\\":4,\\"api\\":\\"https://scripts.example/t4.js\\",\\"searchable\\":1}]}";
        TvBoxConfigParser.Config config=TvBoxConfigParser.parse(json);
        assertEquals(0,config.searchableSiteCount());
        assertTrue(config.sites.get(0).requiresPluginRuntime());
        assertTrue(config.sites.get(1).requiresPluginRuntime());
        assertTrue(config.sites.get(0).hasJarReference());
        assertTrue(config.sites.get(1).hasScriptReference());
        assertFalse(config.sites.get(1).hasJarReference());
    }

    @Test public void supportsSingleLiveUrlAndMultiRepositoryManifest() {
        String json="{\"urls\":[{\"name\":\"仓库A\",\"url\":\"https://a.example/tvbox.json\"}],"
                +"\"lives\":[{\"name\":\"地方台\",\"channels\":[{\"name\":\"新闻综合\",\"url\":\"http://live.example/news.m3u8\"}]}]}";
        TvBoxConfigParser.Config config=TvBoxConfigParser.parse(json);
        assertEquals(1,config.depots.size());
        assertEquals("仓库A",config.depots.get(0).name);
        assertEquals(1,config.lives.get(0).channels.get(0).urls.size());
    }

    @Test public void ignoresUnsafeOrUnsupportedLiveUrls() {
        String json="{\"lives\":[{\"group\":\"G\",\"channels\":["
                +"{\"name\":\"bad\",\"url\":\"file:///etc/passwd\"},"
                +"{\"name\":\"good\",\"url\":\"https://live.example/a.m3u8\"}]}]}";
        TvBoxConfigParser.Config config=TvBoxConfigParser.parse(json);
        assertEquals(1,config.lives.get(0).channels.size());
        assertEquals("good",config.lives.get(0).channels.get(0).name);
    }

    @Test public void rejectsEmptyMalformedAndOversizedConfigurations() {
        assertThrows(IllegalArgumentException.class,()->TvBoxConfigParser.parse(" "));
        assertThrows(IllegalArgumentException.class,()->TvBoxConfigParser.parse("{bad"));
        assertThrows(IllegalArgumentException.class,()->TvBoxConfigParser.parse(
                new String(new char[TvBoxConfigParser.MAX_CONFIG_CHARS+1]).replace('\0',' ')));
    }
}
