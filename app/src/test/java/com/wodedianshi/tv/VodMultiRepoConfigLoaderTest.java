package com.wodedianshi.tv;

import org.junit.Test;
import com.wodedianshi.tv.yingshicang.CatalogBook;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class VodMultiRepoConfigLoaderTest {
    @Test public void loadsEveryDepotEntryAndRetainsRepositoryLabels() {
        Map<String,String> configs=new HashMap<>();
        configs.put("https://example.test/a.json",
                "{\"spider\":\"https://example.test/spider-a.jar\",\"sites\":[{\"key\":\"a\",\"name\":\"A站\",\"type\":1,\"api\":\"https://a.test/api.php/provide/vod\"},{\"key\":\"csp_demo\",\"name\":\"Spider站甲\",\"type\":3,\"api\":\"csp_Demo\"}]}");
        configs.put("https://example.test/b.json",
                "{\"spider\":\"https://example.test/spider.jar\",\"sites\":[{\"key\":\"b\",\"name\":\"B站\",\"type\":1,\"api\":\"https://b.test/api.php/provide/vod\"},{\"key\":\"csp_demo\",\"name\":\"Spider站\",\"type\":3,\"api\":\"csp_Demo\"}]}");
        String depot="{\"urls\":[{\"name\":\"仓库甲\",\"url\":\"https://example.test/a.json\"},{\"name\":\"仓库乙\",\"url\":\"https://example.test/b.json\"}]}";
        VodMultiRepoConfigLoader.Result result=VodMultiRepoConfigLoader.load(depot,"",
                url->{String value=configs.get(url);if(value==null)throw new IllegalArgumentException("missing");return value;});
        assertEquals(2,result.repositories.size());
        assertEquals(2,result.sources.size());
        assertTrue(result.sources.get(0).name.startsWith("仓库甲 · "));
        assertTrue(result.sources.get(1).name.startsWith("仓库乙 · "));
        assertEquals(2,result.spiders.size());
        assertTrue(result.spiders.get(0).name.startsWith("仓库甲 · "));
        assertEquals("https://example.test/spider-a.jar",result.spiders.get(0).jar);
        assertTrue(result.spiders.get(1).name.startsWith("仓库乙 · "));
        assertEquals("https://example.test/spider.jar",result.spiders.get(1).jar);
        assertTrue(result.failures.toString(),result.failures.isEmpty());
    }

    @Test public void acceptsYingShiCangSourceNameAndSourceUrlAliases() throws Exception {
        Map<String,String> configs=new HashMap<>();
        String child=new org.json.JSONObject().put("sites",new org.json.JSONArray().put(
                new org.json.JSONObject().put("key","legacy").put("name","Legacy站")
                        .put("type",1).put("api","https://legacy.test/api.php/provide/vod"))).toString();
        configs.put("https://example.test/string.json",child);
        configs.put("https://example.test/api.json",child.replace("legacy","api"));
        String depot=new org.json.JSONObject().put("urls",new org.json.JSONArray()
                .put(new org.json.JSONObject().put("sourceName","来源仓").put("sourceUrl","https://example.test/string.json"))
                .put(new org.json.JSONObject().put("name","API仓").put("url","https://example.test/api.json"))).toString();
        VodMultiRepoConfigLoader.Result result=VodMultiRepoConfigLoader.load(depot,"",
                url->{String value=configs.get(url);if(value==null)throw new IllegalArgumentException("missing");return value;});
        assertEquals(2,result.repositories.size());
        assertEquals(2,result.sources.size());
        assertTrue(result.sources.get(0).name.startsWith("来源仓 · "));
        assertTrue(result.sources.get(1).name.startsWith("API仓 · "));
    }

    @Test public void expandsNestedDepotsAndStopsUrlLoops() {
        Map<String,String> configs=new HashMap<>();
        configs.put("https://example.test/nested.json",
                "{\"urls\":[{\"name\":\"内层仓\",\"url\":\"https://example.test/a.json\"}]}");
        configs.put("https://example.test/a.json",
                "{\"sites\":[{\"key\":\"a\",\"name\":\"A站\",\"type\":1,\"api\":\"https://a.test/api.php/provide/vod\"}]}");
        String depot="{\"storeHouse\":[{\"sourceName\":\"外层\",\"sourceUrl\":\"https://example.test/nested.json\"},{\"sourceName\":\"重复\",\"sourceUrl\":\"https://example.test/nested.json\"}]}";
        VodMultiRepoConfigLoader.Result result=VodMultiRepoConfigLoader.load(depot,
                "https://example.test/index.json",
                url->{String value=configs.get(url);if(value==null)throw new IllegalArgumentException("missing");return value;});
        assertEquals(1,result.sources.size());
        assertEquals(1,result.repositories.size());
        assertTrue(result.sources.get(0).name.startsWith("外层 / 内层仓 · "));
        CatalogBook.Subscription rootCatalog=result.catalogBook.find("https://example.test/index.json");
        assertNotNull(rootCatalog);
        CatalogBook.Store nestedStore=rootCatalog.store("https://example.test/nested.json");
        assertNotNull(nestedStore);
        // The nested depot's "urls" are lines inside that store, not sibling stores
        // in the root catalog. CatalogBook deliberately preserves this hierarchy.
        assertEquals(1,nestedStore.lines.size());
        assertEquals("https://example.test/a.json",nestedStore.lines.get(0).url);
    }

    @Test public void keepsSameSpiderKeyFromDifferentRepositoriesAsDistinctProviders() {
        Map<String,String> configs=new HashMap<>();
        configs.put("https://example.test/a.json",
                "{\"spider\":\"https://example.test/a.jar\",\"sites\":[{\"key\":\"csp_demo\",\"name\":\"Demo A\",\"type\":3,\"api\":\"csp_Demo\"}]}");
        configs.put("https://example.test/b.json",
                "{\"spider\":\"https://example.test/b.jar\",\"sites\":[{\"key\":\"csp_demo\",\"name\":\"Demo B\",\"type\":3,\"api\":\"csp_Demo\"}]}");
        String depot="{\"urls\":[{\"name\":\"仓库甲\",\"url\":\"https://example.test/a.json\"},{\"name\":\"仓库乙\",\"url\":\"https://example.test/b.json\"}]}";
        VodMultiRepoConfigLoader.Result result=VodMultiRepoConfigLoader.load(depot,"",
                url->{String value=configs.get(url);if(value==null)throw new IllegalArgumentException("missing");return value;});
        assertEquals(2,result.spiders.size());
        assertEquals(result.spiders.get(0).key,result.spiders.get(1).key);
        assertNotEquals(VodSpiderIdentity.token(result.spiders.get(0)),
                VodSpiderIdentity.token(result.spiders.get(1)));
    }

    @Test public void importsYingShiCangStoreHouseEntriesAndRelativeUrls() throws Exception {
        Map<String,String> configs=new HashMap<>();
        configs.put("https://example.test/stores/a.json",
                "{\"sites\":[{\"key\":\"a\",\"name\":\"A站\",\"type\":1,\"api\":\"https://a.test/api.php/provide/vod\"}]}");
        configs.put("https://example.test/stores/b.json",
                "{\"sites\":[{\"key\":\"b\",\"name\":\"B站\",\"type\":1,\"api\":\"https://b.test/api.php/provide/vod\"}]}");
        String depot="{\"storeHouse\":[{\"sourceName\":\"甲仓\",\"sourceUrl\":\"a.json\"},{\"name\":\"乙仓\",\"url\":\"https://example.test/stores/b.json\"}]}";
        VodMultiRepoConfigLoader.Result result=VodMultiRepoConfigLoader.load(depot,
                "https://example.test/stores/index.json",
                url->{String value=configs.get(url);if(value==null)throw new IllegalArgumentException("missing");return value;});
        assertEquals(2,result.repositories.size());
        assertEquals(2,result.sources.size());
        assertTrue(result.sources.get(0).name.startsWith("甲仓 · "));
        assertTrue(result.sources.get(1).name.startsWith("乙仓 · "));
        CatalogBook.Subscription catalog=result.catalogBook.find("https://example.test/stores/index.json");
        assertNotNull(catalog);
        assertEquals(1,catalog.store("https://example.test/stores/a.json").lines.size());
        assertEquals(1,catalog.store("https://example.test/stores/b.json").lines.size());
        assertTrue(result.failures.toString(),result.failures.isEmpty());
    }

    @Test public void expandsNestedStoreHouseEntries() throws Exception {
        Map<String,String> configs=new HashMap<>();
        configs.put("https://example.test/nested.json",
                "{\"storeHouse\":[{\"sourceName\":\"内层仓\",\"sourceUrl\":\"https://example.test/a.json\"}]}");
        configs.put("https://example.test/a.json",
                "{\"sites\":[{\"key\":\"a\",\"name\":\"A站\",\"type\":1,\"api\":\"https://a.test/api.php/provide/vod\"}]}");
        String depot="{\"storeHouse\":[{\"sourceName\":\"外层\",\"sourceUrl\":\"https://example.test/nested.json\"}]}";
        VodMultiRepoConfigLoader.Result result=VodMultiRepoConfigLoader.load(depot,
                "https://example.test/index.json",
                url->{String value=configs.get(url);if(value==null)throw new IllegalArgumentException("missing");return value;});
        assertEquals(1,result.sources.size());
        assertEquals(1,result.repositories.size());
        assertTrue(result.sources.get(0).name.startsWith("外层 / 内层仓 · "));
        CatalogBook.Subscription catalog=result.catalogBook.find("https://example.test/index.json");
        assertNotNull(catalog);
        assertNotNull(catalog.store("https://example.test/nested.json"));
        assertNotNull(catalog.store("https://example.test/a.json"));
        assertEquals(1,catalog.store("https://example.test/a.json").lines.size());
    }
}
