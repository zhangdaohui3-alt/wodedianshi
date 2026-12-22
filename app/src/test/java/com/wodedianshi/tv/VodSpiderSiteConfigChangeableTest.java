package com.wodedianshi.tv;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class VodSpiderSiteConfigChangeableTest {
    @Test public void defaultsToFongMiEditableMode() throws Exception {
        VodSpiderSiteConfig config = VodSpiderSiteConfig.parse(new JSONObject()
                .put("type", 3).put("key", "demo").put("name", "Demo")
                .put("api", "csp_Demo"));
        assertEquals(1, config.changeable);
        assertEquals(1, config.toJson(true).getInt("changeable"));
    }

    @Test public void preservesKeepExistingAndFixedModes() throws Exception {
        VodSpiderSiteConfig keep = VodSpiderSiteConfig.parse(new JSONObject()
                .put("type", 3).put("key", "keep").put("name", "Keep")
                .put("api", "csp_Keep").put("changeable", 0));
        VodSpiderSiteConfig fixed = VodSpiderSiteConfig.parse(new JSONObject()
                .put("type", 3).put("key", "fixed").put("name", "Fixed")
                .put("api", "csp_Fixed").put("changeable", 2));

        assertEquals(0, keep.changeable);
        assertEquals(2, fixed.changeable);
        assertEquals(0, keep.toJson(true).getInt("changeable"));
        assertEquals(2, fixed.toJson(true).getInt("changeable"));
    }

    @Test public void normalizesUnsupportedModeToEditable() throws Exception {
        VodSpiderSiteConfig config = VodSpiderSiteConfig.parse(new JSONObject()
                .put("type", 3).put("key", "bad").put("name", "Bad")
                .put("api", "csp_Bad").put("changeable", 9));
        assertEquals(1, config.changeable);
    }

    @Test public void keepsModeWhenDescriptorIsCopied() throws Exception {
        VodSpiderSiteConfig original = VodSpiderSiteConfig.parse(new JSONObject()
                .put("type", 3).put("key", "copy").put("name", "Copy")
                .put("api", "csp_Copy").put("changeable", 2));
        assertEquals(2, original.withName("Repo").changeable);
        assertEquals(2, original.withJar("demo.jar").changeable);
        assertEquals(2, original.withApi("csp_Copy2").changeable);
        assertEquals(2, original.withParsers(java.util.Collections.emptyList()).changeable);
    }
}
