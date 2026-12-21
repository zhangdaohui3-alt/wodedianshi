package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderSiteConfigRulesTest {
    @Test public void retainsRootRulesAcrossDescriptorCopiesAndSerialization() throws Exception {
        JSONObject site = new JSONObject()
                .put("type", 3)
                .put("key", "csp_demo")
                .put("name", "Demo")
                .put("api", "https://example.com/api");
        JSONArray rules = new JSONArray()
                .put(new JSONObject()
                        .put("hosts", new JSONArray().put("*.example.com"))
                        .put("regex", new JSONArray().put("\\.m3u8(?:\\?|$)"))
                        .put("exclude", new JSONArray().put("广告")));
        VodSpiderSiteConfig parsed = VodSpiderSiteConfig.parse(site, "", rules);
        assertEquals(rules.toString(), parsed.rulesJson);
        assertEquals(rules.toString(), parsed.withParsers(parsed.parsers).withJar("demo.jar")
                .withApi("https://example.com/new-api").toJson(true).getJSONArray("rules").toString());
    }

    @Test public void legacyParseWithoutRootRulesRemainsCompatible() throws Exception {
        JSONObject site = new JSONObject()
                .put("type", 3)
                .put("key", "csp_demo")
                .put("name", "Demo")
                .put("api", "https://example.com/api");
        VodSpiderSiteConfig parsed = VodSpiderSiteConfig.parse(site);
        assertEquals("", parsed.rulesJson);
        assertFalse(parsed.toJson(true).has("rules"));
    }
}
