package com.wodedianshi.tv;

import com.github.catvod.net.NetOptions;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CatVodNetOptionsCompatibilityTest {
    @Test public void parsesCommonCatVodRequestOptions() {
        NetOptions options = NetOptions.from("{\"method\":\"post\",\"timeout\":7000,"
                + "\"callTimeout\":9000,\"redirect\":0,\"buffer\":2,"
                + "\"postType\":\"form\",\"cookie\":true,"
                + "\"headers\":{\"Content-Type\":\"text/plain; charset=GBK\"},"
                + "\"body\":\"a=1\",\"data\":{\"query\":\"abc\"},"
                + "\"params\":{\"page\":2}}");
        assertEquals("POST", options.method);
        assertEquals(7000, options.getTimeout());
        assertEquals(9000, options.getCallTimeout());
        assertFalse(options.isRedirect());
        assertEquals(2, options.getBuffer());
        assertEquals("form", options.getPostType());
        assertTrue(options.isCookie());
        assertEquals("a=1", options.getBody());
        assertEquals("abc", options.getData().getAsJsonObject().get("query").getAsString());
        assertEquals(2, options.getParams().getAsJsonObject().get("page").getAsInt());
        assertEquals("GBK", options.getCharset());
        assertTrue(options.getHeader().containsKey("Content-Type"));
    }

    @Test public void exposesCatVodNetBinaryEntryPoints() throws Exception {
        assertEquals(NetOptions.class, NetOptions.from(null).getClass());
        assertEquals(com.google.gson.JsonElement.class, NetOptions.class.getMethod("getData").getReturnType());
        assertEquals(Object[].class, com.github.catvod.net.Net.class.getMethod("reqParts", String.class, String.class).getReturnType());
        assertEquals(com.github.catvod.net.Net.Result.class, com.github.catvod.net.Net.class.getMethod("request", String.class, NetOptions.class).getReturnType());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsUnsupportedBufferModes() {
        NetOptions.from("{\"buffer\":4}");
    }
}
