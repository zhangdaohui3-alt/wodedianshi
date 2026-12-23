package com.wodedianshi.tv;

import org.junit.Test;
import org.json.JSONObject;
import static org.junit.Assert.*;

public class VodSourceImportParserTest {

    @Test public void importsAndValidatesSiteRequestHeaders() {
        String json = "{\"sites\":[{\"type\":4,\"name\":\"带请求头的T4\","
                + "\"api\":\"https://t4.example/api\","
                + "\"header\":{\"Referer\":\"https://site.example/\","
                + "\"User-Agent\":\"MyTV\",\"Bad\\r\\nName\":\"ignored\"}}]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(1, result.sources.size());
        assertEquals("https://site.example/", result.sources.get(0).requestHeaders.get("Referer"));
        assertEquals("MyTV", result.sources.get(0).requestHeaders.get("User-Agent"));
        assertFalse(result.sources.get(0).requestHeaders.containsKey("Bad\r\nName"));
    }

    @Test public void importsT4HttpAndPreservesStructuredExtension() throws Exception {
        String json = "{\"sites\":[{\"type\":4,\"name\":\"T4影视\","
                + "\"api\":\"https://t4.example/api?token=abc\","
                + "\"ext\":{\"class\":\"动作\",\"year\":\"2026\"}}]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(1, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.T4_HTTP, result.sources.get(0).kind);
        JSONObject extension = new JSONObject(result.sources.get(0).extension);
        assertEquals("动作", extension.getString("class"));
        assertEquals("2026", extension.getString("year"));
        assertTrue(result.rejected.isEmpty());
    }

    @Test public void preservesEncodedReservedCharactersInSourceEndpointQuery() {
        String normalized = VodSourceDefinition.normalizeUrl(
                "https://CMS.example/api/?token=a%26b%3Dc%2Fd");
        assertEquals("https://cms.example/api?token=a%26b%3Dc%2Fd", normalized);
    }

    @Test public void importsMultipleCmsSitesAndDeduplicates() {
        String json = "{\"sites\":["
                + "{\"key\":\"one\",\"name\":\"来源一\",\"api\":\"https://one.example/api.php/provide/vod/\"},"
                + "{\"key\":\"two\",\"name\":\"来源二\",\"api\":\"https://two.example/api.php/provide/vod/\"},"
                + "{\"key\":\"duplicate\",\"name\":\"重复\",\"api\":\"https://one.example/api.php/provide/vod\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(2, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.CMS_JSON, result.sources.get(0).kind);
    }

    @Test public void importsExplicitJsonCmsTypeAndAcceptsMissingTypeForLegacyConfigs() {
        String json = "{\"sites\":["
                + "{\"type\":1,\"name\":\"JSON CMS\",\"api\":\"https://cms.example/api.php/provide/vod/\"},"
                + "{\"name\":\"旧配置\",\"api\":\"https://legacy.example/api.php/provide/vod/\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(2, result.sources.size());
        assertTrue(result.rejected.isEmpty());
    }

    @Test public void acceptsXmlTypeZeroAndRejectsSpiderButImportsT4() {
        String json = "{\"sites\":["
                + "{\"type\":0,\"name\":\"XML\",\"api\":\"https://xml.example/api.php\"},"
                + "{\"type\":3,\"name\":\"Spider\",\"api\":\"csp_Demo\"},"
                + "{\"type\":4,\"name\":\"T4\",\"api\":\"https://t4.example/api/\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(2, result.sources.size());
        assertEquals("XML", result.sources.get(0).name);
        assertEquals(VodSourceDefinition.Kind.CMS_XML, result.sources.get(0).kind);
        assertEquals(VodSourceDefinition.Kind.T4_HTTP, result.sources.get(1).kind);
        assertEquals(1, result.rejected.size());
        assertTrue(result.rejected.get(0).contains("type=3"));
    }

    @Test public void skipsSitesThatDisableSearch() {
        String json = "{\"sites\":["
                + "{\"type\":1,\"searchable\":0,\"name\":\"不可搜索\",\"api\":\"https://cms.example/api\"},"
                + "{\"type\":1,\"searchable\":1,\"name\":\"可搜索\",\"api\":\"https://search.example/api\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(1, result.sources.size());
        assertEquals("可搜索", result.sources.get(0).name);
        assertEquals(1, result.rejected.size());
    }

    @Test public void convertsGithubBlobAndRejectsRemoteScripts() {
        String json = "{\"sites\":["
                + "{\"name\":\"公开配置\",\"api\":\"https://github.com/example/catalog/blob/main/sources.json\"},"
                + "{\"name\":\"脚本源\",\"api\":\"https://example.org/spider.jar\"},"
                + "{\"name\":\"JS脚本\",\"api\":\"https://example.org/source.js\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(1, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.GITHUB_RAW, result.sources.get(0).kind);
        assertEquals("https://raw.githubusercontent.com/example/catalog/main/sources.json",
                result.sources.get(0).url);
        assertEquals(2, result.rejected.size());
    }

    @Test public void rejectsGitHubRepositoryPagesWithoutAFetchableFile() {
        VodSourceImportParser.Result result = VodSourceImportParser.parse(
                "https://github.com/example/catalog");
        assertTrue(result.sources.isEmpty());
        assertEquals(1, result.rejected.size());
        assertTrue(result.rejected.get(0).contains("raw JSON"));
    }

    @Test public void importsNestedCmsRecordsIncludingAdultAndRejectsInactiveAndExecutableRecords() {
        String json = "{\"schema\":1,\"records\":["
                + "{\"id\":\"cms-json\",\"name\":\"CMS JSON\",\"form\":\"cms_json\",\"adult\":false,\"lifecycle\":\"active\",\"site\":{\"type\":1,\"name\":\"CMS JSON\",\"api\":\"https://json.example/api.php/provide/vod/\"}},"
                + "{\"id\":\"cms-xml\",\"name\":\"CMS XML\",\"form\":\"cms_xml\",\"adult\":false,\"lifecycle\":\"active\",\"site\":{\"type\":0,\"name\":\"CMS XML\",\"api\":\"https://xml.example/api.php\"}},"
                + "{\"name\":\"adult\",\"form\":\"cms_json\",\"adult\":true,\"lifecycle\":\"active\",\"site\":{\"type\":1,\"name\":\"adult\",\"api\":\"https://adult.example/api\"}},"
                + "{\"name\":\"retired\",\"form\":\"cms_json\",\"adult\":false,\"lifecycle\":\"retired\",\"site\":{\"type\":1,\"name\":\"retired\",\"api\":\"https://retired.example/api\"}},"
                + "{\"name\":\"spider\",\"form\":\"spider\",\"adult\":false,\"lifecycle\":\"active\",\"site\":{\"type\":3,\"name\":\"spider\",\"api\":\"https://example.org/spider.jar\"}}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(3, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.CMS_JSON, result.sources.get(0).kind);
        assertEquals(VodSourceDefinition.Kind.CMS_XML, result.sources.get(1).kind);
        assertEquals("adult", result.sources.get(2).name);
        assertEquals("https://adult.example/api", result.sources.get(2).url);
        assertEquals(2, result.rejected.size());
    }

    @Test public void importsNewlineSeparatedM3uAndCmsUrls() {
        VodSourceImportParser.Result result = VodSourceImportParser.parse(
                "https://feeds.example/movies.m3u\nhttps://cms.example/api.php/provide/vod/");
        assertEquals(2, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.M3U, result.sources.get(0).kind);
        assertEquals(VodSourceDefinition.Kind.CMS_JSON, result.sources.get(1).kind);
    }

    @Test public void classifiesRawAndBlobGithubPlaylistsAsM3u() {
        VodSourceDefinition raw = VodSourceDefinition.fromUrl(
                "https://raw.githubusercontent.com/example/catalog/main/movies.m3u", "");
        VodSourceDefinition blob = VodSourceDefinition.fromUrl(
                "https://github.com/example/catalog/blob/main/movies.m3u8", "");
        assertEquals(VodSourceDefinition.Kind.M3U, raw.kind);
        assertEquals(VodSourceDefinition.Kind.M3U, blob.kind);
        assertEquals("https://raw.githubusercontent.com/example/catalog/main/movies.m3u8",
                blob.url);
    }

    @Test public void rejectsNonHttpAndCredentialBearingUrls() {
        VodSourceImportParser.Result result = VodSourceImportParser.parse(
                "file:///sdcard/source.m3u\nhttps://user:pass@example.org/api");
        assertTrue(result.sources.isEmpty());
        assertEquals(2, result.rejected.size());
    }

    @Test public void extractsTypeThreeSpiderDescriptorsSeparatelyAndPreservesMetadata() throws Exception {
        String json = "{\"sites\":["
                + "{\"type\":3,\"key\":\"demo\",\"name\":\"Demo Spider\","
                + "\"api\":\"csp_Demo\",\"jar\":\"https://example.org/spider.jar\","
                + "\"ext\":\"token=abc\",\"timeout\":19,\"searchable\":1,"
                + "\"quickSearch\":0,\"header\":{\"Referer\":\"https://example.org/\"}},"
                + "{\"type\":1,\"name\":\"CMS\",\"api\":\"https://cms.example/api\"}"
                + "]}";
        java.util.List<VodSpiderSiteConfig> spiders = VodSourceImportParser.parseSpiderSites(json);
        assertEquals(1, spiders.size());
        VodSpiderSiteConfig spider = spiders.get(0);
        assertEquals("demo", spider.key);
        assertEquals("csp_Demo", spider.api);
        assertEquals("https://example.org/spider.jar", spider.jar);
        assertEquals(19, spider.timeoutSeconds);
        assertEquals("https://example.org/", spider.headers.get("Referer"));
        assertFalse(spider.quickSearch);
        org.json.JSONObject persisted = spider.toJson(false);
        assertEquals(3, persisted.getInt("type"));
        assertFalse(persisted.getBoolean("enabled"));
        VodSpiderSiteConfig restored = VodSpiderSiteConfig.parse(persisted);
        assertEquals(spider.api, restored.api);
        assertEquals(spider.ext, restored.ext);
    }

    @Test public void spiderDescriptorsAreNotMixedIntoCmsRegistryParser() {
        String json = "{\"sites\":[{\"type\":3,\"key\":\"demo\","
                + "\"name\":\"Spider\",\"api\":\"csp_Demo\"}]}";
        VodSourceImportParser.Result cms = VodSourceImportParser.parse(json);
        assertTrue(cms.sources.isEmpty());
        assertEquals(1, VodSourceImportParser.parseSpiderSites(json).size());
    }
    @Test public void resolvesRelativeQuickJsApiAndSharedJarAgainstRemoteConfigUrl() {
        String json = "{\"spider\":\"../jar/shared.jar\",\"sites\":["
                + "{\"type\":3,\"key\":\"js\",\"name\":\"JS Spider\",\"api\":\"./javascript/spider.js\"}]}";
        java.util.List<VodSpiderSiteConfig> sites = VodSourceImportParser.parseSpiderSites(
                json, "https://cdn.example/config/tvbox/config.json");
        assertEquals(1, sites.size());
        assertEquals("https://cdn.example/config/tvbox/javascript/spider.js", sites.get(0).api);
        assertEquals("https://cdn.example/config/jar/shared.jar", sites.get(0).jar);
    }

    @Test public void importsTopLevelTvBoxParsesIncludingJarExtensionTypes() {
        String json="{\"spider\":\"https://example.org/shared.jar\","
                + "\"parses\":["
                + "{\"name\":\"JSON\",\"type\":1,\"url\":\"https://json.example/?url=\","
                + "\"ext\":{\"flag\":[\"qq\"],\"header\":{\"User-Agent\":\"MyTV-UA\"}}},"
                + "{\"name\":\"JarJson\",\"type\":2,\"url\":\"ParserA\"},"
                + "{\"name\":\"JarMix\",\"type\":3,\"url\":\"ParserB\"}],"
                + "\"sites\":[{\"type\":3,\"key\":\"demo\",\"name\":\"Demo\","
                + "\"api\":\"csp_Demo\"}]}";
        java.util.List<VodSpiderSiteConfig> sites=VodSourceImportParser.parseSpiderSites(json);
        assertEquals(1,sites.size());
        VodSpiderSiteConfig site=sites.get(0);
        assertEquals(3,site.parsers.size());
        assertEquals(1,site.parsers.get(0).type);
        assertEquals(2,site.parsers.get(1).type);
        assertEquals("ParserA",site.parsers.get(1).url);
        assertEquals(3,site.parsers.get(2).type);
        assertEquals("ParserB",site.parsers.get(2).url);
        assertEquals("MyTV-UA",site.parsers.get(0).headers.get("User-Agent"));
        assertEquals("https://example.org/shared.jar",site.jar);
    }


    @Test public void importsTopLevelTvBoxParsesIncludingAggregateType() {
        String json="{\"spider\":\"https://example.org/shared.jar\","
                + "\"parses\":["
                + "{\"name\":\"JSON\",\"type\":1,\"url\":\"https://json.example/?url=\","
                + "\"header\":{\"Origin\":\"https://alias.example\"},"
                + "\"ext\":{\"flag\":[\"qq\"],\"header\":{\"User-Agent\":\"MyTV-UA\"}}},"
                + "{\"name\":\"JarJson\",\"type\":2,\"url\":\"ParserA\"},"
                + "{\"name\":\"JarMix\",\"type\":3,\"url\":\"ParserB\"},"
                + "{\"name\":\"超级解析\",\"type\":4}],"
                + "\"sites\":[{\"type\":3,\"key\":\"demo\",\"name\":\"Demo\","
                + "\"api\":\"csp_Demo\"}]}";
        java.util.List<VodSpiderSiteConfig> sites=VodSourceImportParser.parseSpiderSites(json);
        assertEquals(1,sites.size());
        VodSpiderSiteConfig site=sites.get(0);
        assertEquals(4,site.parsers.size());
        assertEquals(1,site.parsers.get(0).type);
        assertEquals(2,site.parsers.get(1).type);
        assertEquals("ParserA",site.parsers.get(1).url);
        assertEquals(3,site.parsers.get(2).type);
        assertEquals("ParserB",site.parsers.get(2).url);
        assertEquals(4,site.parsers.get(3).type);
        assertEquals("MyTV-UA",site.parsers.get(0).headers.get("User-Agent"));
        assertEquals("https://alias.example",site.parsers.get(0).headers.get("Origin"));
        assertEquals("https://example.org/shared.jar",site.jar);
    }

    @Test public void importsTopLevelRulesIntoEverySpiderDescriptor() throws Exception {
        org.json.JSONObject rule = new org.json.JSONObject()
                .put("name", "media")
                .put("hosts", new org.json.JSONArray().put("*.media.example"))
                .put("regex", new org.json.JSONArray().put(".m3u8"));
        org.json.JSONArray sitesJson = new org.json.JSONArray()
                .put(new org.json.JSONObject().put("type", 3).put("key", "one")
                        .put("name", "One").put("api", "csp_One"))
                .put(new org.json.JSONObject().put("type", 3).put("key", "two")
                        .put("name", "Two").put("api", "csp_Two"));
        String json = new org.json.JSONObject().put("rules", new org.json.JSONArray().put(rule))
                .put("sites", sitesJson).toString();
        java.util.List<VodSpiderSiteConfig> sites = VodSourceImportParser.parseSpiderSites(json);
        assertEquals(2, sites.size());
        for (VodSpiderSiteConfig site : sites) {
            assertNotNull(site.rulesJson);
            assertTrue(site.rulesJson.contains("media.example"));
            assertTrue(site.rulesJson.contains("m3u8"));
        }
    }

    @Test public void resolvesRelativeTvBoxParserEndpointsAgainstChildDepotConfig() {
        String json = "{\"spider\":\"./spider.jar\","
                + "\"parses\":["
                + "{\"name\":\"JSON解析\",\"type\":1,\"url\":\"../parse/json.php?url=\"},"
                + "{\"name\":\"JAR解析\",\"type\":2,\"url\":\"ParserA\"}],"
                + "\"sites\":[{\"type\":3,\"key\":\"demo\",\"name\":\"Demo\","
                + "\"api\":\"csp_Demo\"}]}";
        java.util.List<VodSpiderSiteConfig> sites = VodSourceImportParser.parseSpiderSites(
                json, "https://cdn.example/configs/depots/vod/config.json");
        assertEquals(1, sites.size());
        VodSpiderSiteConfig site = sites.get(0);
        assertEquals("https://cdn.example/configs/depots/vod/spider.jar", site.jar);
        assertEquals(2, site.parsers.size());
        assertEquals("https://cdn.example/configs/depots/parse/json.php?url=",
                site.parsers.get(0).url);
        assertEquals("ParserA", site.parsers.get(1).url);
    }


    @Test public void keepsSameKeyApiAndJarWhenExecutionMetadataDiffers() {
        String json = "{\"sites\":["
                + "{\"type\":3,\"key\":\"demo\",\"name\":\"Demo A\","
                + "\"api\":\"csp_Demo\",\"jar\":\"https://same.example/spider.jar\","
                + "\"ext\":\"token=alpha\",\"header\":{\"Referer\":\"https://a.example/\"}},"
                + "{\"type\":3,\"key\":\"demo\",\"name\":\"Demo B\","
                + "\"api\":\"csp_Demo\",\"jar\":\"https://same.example/spider.jar\","
                + "\"ext\":\"token=beta\",\"header\":{\"Referer\":\"https://b.example/\"}}"
                + "]}";
        java.util.List<VodSpiderSiteConfig> sites = VodSourceImportParser.parseSpiderSites(json);
        assertEquals(2, sites.size());
        assertNotEquals(VodSpiderRegistryStore.identity(sites.get(0)),
                VodSpiderRegistryStore.identity(sites.get(1)));
    }

    @Test public void sameExecutionDescriptorWithDifferentDisplayNamesIsImportedOnce() {
        String json = "{\"sites\":["
                + "{\"type\":3,\"key\":\"demo\",\"name\":\"仓库甲 · Demo\","
                + "\"api\":\"csp_Demo\",\"jar\":\"https://same.example/spider.jar\"},"
                + "{\"type\":3,\"key\":\"demo\",\"name\":\"仓库乙 · Demo\","
                + "\"api\":\"csp_Demo\",\"jar\":\"https://same.example/spider.jar\"}"
                + "]}";
        assertEquals(1, VodSourceImportParser.parseSpiderSites(json).size());
    }

}
