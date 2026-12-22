package com.wodedianshi.tv;

import com.github.catvod.crawler.Spider;
import com.github.catvod.utils.Dialog;
import org.junit.Test;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import static org.junit.Assert.assertNotNull;

public class VodSpiderBaseAbiCompatibilityTest {
    @Test public void exposesFongMiSpiderEntryPoints() throws Exception {
        assertMethod("init", android.content.Context.class, String.class);
        assertMethod("homeContent", boolean.class);
        assertMethod("homeVideoContent");
        assertMethod("categoryContent", String.class, String.class, boolean.class, java.util.HashMap.class);
        assertMethod("detailContent", List.class);
        assertMethod("searchContent", String.class, boolean.class, String.class);
        assertMethod("playerContent", String.class, String.class, List.class);
        assertMethod("proxy", Map.class);
        assertMethod("action", String.class);
        assertMethod("danmaku", String.class, java.util.function.Consumer.class);
        assertNotNull(Spider.class.getField("siteKey"));
        assertNotNull(Spider.class.getField("net"));
        assertNotNull(Spider.class.getField("local"));
        assertNotNull(Spider.class.getField("js"));
    }
    @Test public void exposesDialogCompatibilitySignatures() throws Exception {
        assertNotNull(Dialog.class.getMethod("show", org.json.JSONObject.class));
        assertNotNull(Dialog.class.getMethod("show", org.json.JSONObject.class, Dialog.Callback.class));
        assertNotNull(Dialog.class.getMethod("close"));
    }
    private static void assertMethod(String name, Class<?>... parameters) throws Exception {
        Method method = Spider.class.getMethod(name, parameters);
        assertNotNull(method);
    }
}
