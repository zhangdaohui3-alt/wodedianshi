package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodSourceBootstrapTest {
    @Test public void importsOnlySearchableScriptFreeCmsProviders() {
        String config = "{\"sites\":["
                + "{\"key\":\"movie\",\"name\":\"国内电影\",\"type\":1,"
                + "\"api\":\"https://movie.example/api.php/provide/vod\",\"searchable\":1},"
                + "{\"key\":\"xml\",\"name\":\"国内综合\",\"type\":0,"
                + "\"api\":\"https://xml.example/api.php/provide/vod/at/xml/\",\"searchable\":1},"
                + "{\"key\":\"spider\",\"name\":\"Spider\",\"type\":3,"
                + "\"api\":\"csp_Remote\",\"searchable\":1},"
                + "{\"key\":\"hidden\",\"name\":\"不开放搜索\",\"type\":1,"
                + "\"api\":\"https://hidden.example/api.php/provide/vod\",\"searchable\":0},"
                + "{\"key\":\"adult\",\"name\":\"成人源\",\"type\":1,"
                + "\"api\":\"https://adult.example/api.php/provide/vod\",\"searchable\":1}"
                + "]}";

        List<VodSourceDefinition> sources = VodSourceBootstrap.parseSupportedSources(config);
        assertEquals(2, sources.size());
        assertEquals(VodSourceDefinition.Origin.BUILTIN, sources.get(0).origin);
        assertEquals(VodSourceDefinition.Kind.CMS_JSON, sources.get(0).kind);
        assertEquals(VodSourceDefinition.Kind.CMS_XML, sources.get(1).kind);
    }

    @Test public void curatedFongMiAggregateImportsCmsAndRegistersSpiderMetadataSeparately() {
        String config = "{\"spider\":\"https://cdn.example/spider.jar;md5;abc123\","
                + "\"sites\":["
                + "{\"key\":\"cms\",\"name\":\"国内 CMS\",\"type\":1,"
                + "\"api\":\"https://cms.example/api.php/provide/vod\",\"searchable\":1},"
                + "{\"key\":\"spider_demo\",\"name\":\"Spider 站\",\"type\":3,"
                + "\"api\":\"csp_Demo\",\"searchable\":1}]}";

        List<VodSourceDefinition> cms = VodSourceBootstrap.parseSupportedSources(config);
        List<VodSpiderSiteConfig> spiders = VodSourceImportParser.parseSpiderSites(
                config, VodSourceBootstrap.CURATED_TVBOX_FEED);

        assertEquals(1, cms.size());
        assertEquals("国内 CMS", cms.get(0).name);
        assertEquals(1, spiders.size());
        assertEquals("https://cdn.example/spider.jar;md5;abc123", spiders.get(0).jar);
    }

    @Test public void duplicateProviderAddressesAreCollapsed() {
        String config = "{\"sites\":["
                + "{\"key\":\"one\",\"name\":\"源一\",\"type\":1,"
                + "\"api\":\"https://same.example/api.php/provide/vod\",\"searchable\":1},"
                + "{\"key\":\"two\",\"name\":\"源二\",\"type\":1,"
                + "\"api\":\"https://same.example/api.php/provide/vod\",\"searchable\":1}"
                + "]}";
        assertEquals(1, VodSourceBootstrap.parseSupportedSources(config).size());
    }
}
