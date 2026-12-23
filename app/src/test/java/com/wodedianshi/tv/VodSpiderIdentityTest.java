package com.wodedianshi.tv;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class VodSpiderIdentityTest {
    private VodSpiderSiteConfig site(String api, String jar) throws Exception {
        JSONObject value = new JSONObject()
                .put("key", "csp_demo")
                .put("name", "Demo")
                .put("type", 3)
                .put("api", api)
                .put("jar", jar);
        return VodSpiderSiteConfig.parse(value);
    }

    @Test public void sameKeyAcrossDifferentRepositoriesGetsDifferentTokens() throws Exception {
        VodSpiderSiteConfig first = site("csp_Demo", "https://a.example/spider.jar");
        VodSpiderSiteConfig second = site("csp_Demo", "https://b.example/spider.jar");
        String firstToken = VodSpiderIdentity.token(first);
        String secondToken = VodSpiderIdentity.token(second);

        assertNotEquals(firstToken, secondToken);
        assertTrue(VodSpiderIdentity.matches(first, firstToken));
        assertFalse(VodSpiderIdentity.matches(second, firstToken));
        assertTrue(VodSpiderIdentity.matches(second, secondToken));
    }

    @Test public void changedApiOrJarCannotCaptureAnExistingItemIdentity() throws Exception {
        VodSpiderSiteConfig original = site("csp_Demo", "https://a.example/spider.jar");
        VodSpiderSiteConfig changed = site("csp_Demo", "https://a.example/new-spider.jar");
        assertFalse(VodSpiderIdentity.matches(changed, VodSpiderIdentity.token(original)));
    }

    @Test public void legacyKeyOnlyIdentifiersRemainReadable() throws Exception {
        VodSpiderSiteConfig first = site("csp_Demo", "https://a.example/spider.jar");
        VodSpiderSiteConfig second = site("csp_Demo", "https://b.example/spider.jar");
        assertTrue(VodSpiderIdentity.matches(first, "csp_demo"));
        assertTrue(VodSpiderIdentity.matches(second, "csp_demo"));
    }

    @Test public void extAndHeadersArePartOfExecutionIdentity() throws Exception {
        JSONObject firstJson = new JSONObject().put("key", "csp_demo").put("name", "Demo A")
                .put("type", 3).put("api", "csp_Demo")
                .put("jar", "https://same.example/spider.jar")
                .put("ext", "token=alpha")
                .put("header", new JSONObject().put("Referer", "https://a.example/"));
        JSONObject secondJson = new JSONObject().put("key", "csp_demo").put("name", "Demo B")
                .put("type", 3).put("api", "csp_Demo")
                .put("jar", "https://same.example/spider.jar")
                .put("ext", "token=beta")
                .put("header", new JSONObject().put("Referer", "https://b.example/"));
        VodSpiderSiteConfig first = VodSpiderSiteConfig.parse(firstJson);
        VodSpiderSiteConfig second = VodSpiderSiteConfig.parse(secondJson);
        assertNotEquals(VodSpiderRegistryStore.identity(first), VodSpiderRegistryStore.identity(second));
        assertNotEquals(VodSpiderIdentity.token(first), VodSpiderIdentity.token(second));
        assertFalse(VodSpiderIdentity.matches(second, VodSpiderIdentity.token(first)));
    }

    @Test public void legacyFullTripleTokensRemainReadableAfterIdentityUpgrade() throws Exception {
        VodSpiderSiteConfig first = site("csp_Demo", "https://a.example/spider.jar");
        String legacy = "id_" + java.net.URLEncoder.encode(
                VodSpiderRegistryStore.identity(first.key, first.api, first.jar), "UTF-8")
                .replace("+", "%20");
        assertTrue(VodSpiderIdentity.matches(first, legacy));
    }

    @Test public void displayNameAndHeaderObjectOrderDoNotChangeIdentity() throws Exception {
        JSONObject firstHeaders = new JSONObject().put("Referer", "https://site.example/")
                .put("User-Agent", "MyTV");
        JSONObject secondHeaders = new JSONObject().put("User-Agent", "MyTV")
                .put("Referer", "https://site.example/");
        JSONObject firstJson = new JSONObject().put("key", "csp_demo").put("name", "Depot A · Demo")
                .put("type", 3).put("api", "csp_Demo").put("jar", "https://same.example/spider.jar")
                .put("ext", "token=abc").put("header", firstHeaders);
        JSONObject secondJson = new JSONObject().put("key", "csp_demo").put("name", "Depot B · Demo")
                .put("type", 3).put("api", "csp_Demo").put("jar", "https://same.example/spider.jar")
                .put("ext", "token=abc").put("header", secondHeaders);
        assertEquals(VodSpiderRegistryStore.identity(VodSpiderSiteConfig.parse(firstJson)),
                VodSpiderRegistryStore.identity(VodSpiderSiteConfig.parse(secondJson)));
    }
    @Test public void topLevelRulesSurviveRegistryRoundTripAndRemainPartOfIdentity() throws Exception {
        JSONObject firstJson = new JSONObject().put("key", "csp_demo").put("name", "Demo")
                .put("type", 3).put("api", "csp_Demo")
                .put("jar", "https://same.example/spider.jar")
                .put("rules", new org.json.JSONArray().put(new JSONObject()
                        .put("host", "https://a.example").put("regex", "a")));
        JSONObject secondJson = new JSONObject().put("key", "csp_demo").put("name", "Demo")
                .put("type", 3).put("api", "csp_Demo")
                .put("jar", "https://same.example/spider.jar")
                .put("rules", new org.json.JSONArray().put(new JSONObject()
                        .put("host", "https://b.example").put("regex", "b")));
        VodSpiderSiteConfig first = VodSpiderSiteConfig.parse(firstJson);
        VodSpiderSiteConfig second = VodSpiderSiteConfig.parse(secondJson);
        assertNotEquals(VodSpiderRegistryStore.identity(first), VodSpiderRegistryStore.identity(second));
        VodSpiderSiteConfig restored = VodSpiderSiteConfig.parse(first.toJson(false));
        assertEquals(VodSpiderRegistryStore.identity(first), VodSpiderRegistryStore.identity(restored));
    }

    @Test public void displayNameDoesNotChangeExecutionIdentity() throws Exception {
        VodSpiderSiteConfig original = site("csp_Demo", "https://same.example/spider.jar");
        VodSpiderSiteConfig renamed = original.withName("另一个仓库");
        assertEquals(VodSpiderRegistryStore.identity(original), VodSpiderRegistryStore.identity(renamed));
    }

}
