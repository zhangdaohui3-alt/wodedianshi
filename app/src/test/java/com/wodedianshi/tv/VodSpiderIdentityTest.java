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
}
