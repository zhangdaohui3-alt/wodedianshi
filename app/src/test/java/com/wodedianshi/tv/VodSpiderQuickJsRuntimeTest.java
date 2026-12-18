package com.wodedianshi.tv;


import org.json.JSONArray;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class VodSpiderQuickJsRuntimeTest {
    @Test public void preservesTextPostBodyAsUtf8() throws Exception {
        assertArrayEquals("猫vod".getBytes(StandardCharsets.UTF_8),
                VodSpiderQuickJsRuntime.requestBodyBytes("猫vod"));
    }

    @Test public void convertsJsonByteArrayToExactBinaryBody() throws Exception {
        assertArrayEquals(new byte[]{0, 127, (byte)128, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(new JSONArray("[0,127,128,255]")));
    }

    @Test public void convertsJavaListAndBase64Body() throws Exception {
        assertArrayEquals(new byte[]{1, 2, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(Arrays.asList(1, 2, 255)));
        Map<String, Object> base64 = new HashMap<>();
        base64.put("base64", "AP8=");
        assertArrayEquals(new byte[]{0, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(base64));
    }

    @Test public void decodesBase64BodyWithWhitespace() throws Exception {
        Map<String, Object> base64 = new HashMap<>();
        base64.put("base64", "A P8= ");
        assertArrayEquals(new byte[]{0, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(base64));
    }

    @Test public void validatesCookieValuesAndHeaderNamesCaseInsensitively() {
        assertEquals("sid=abc; Path=/",VodSpiderQuickJsRuntime.validateCookieValue(" sid=abc; Path=/ "));
        assertTrue(VodSpiderQuickJsRuntime.hasHeader(
                java.util.Collections.singletonMap("cOoKiE","sid=abc"),"Cookie"));
        assertFalse(VodSpiderQuickJsRuntime.hasHeader(
                java.util.Collections.singletonMap("Referer","https://example.com"),"Cookie"));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.validateCookieValue("sid=abc\r\nInjected: yes"));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.validateCookieValue(" "));
    }

    @Test public void decodesQuickJsBinaryTransportPayloadAndOptionalPrefix() {
        assertArrayEquals(new byte[]{0, (byte) 255},
                VodSpiderQuickJsRuntime.decodeProxyBase64Body("AP8="));
        assertArrayEquals(new byte[]{0, (byte) 255},
                VodSpiderQuickJsRuntime.decodeProxyBase64Body("base64,AP8="));
    }

    @Test public void rejectsInvalidQuickJsBinaryTransportPayload() {
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.decodeProxyBase64Body("not-base64"));
    }

    @Test public void parsesQuickJsLiveDanmakuEventsAsJsonObjects() throws Exception {
        org.json.JSONObject item = VodSpiderQuickJsRuntime.parseDanmakuItem(
                "{\"text\":\"live message\",\"color\":6737151}");
        assertEquals("live message", item.getString("text"));
        assertEquals(6737151, item.getInt("color"));
    }

    @Test public void rejectsMalformedQuickJsLiveDanmakuEvents() {
        assertThrows(org.json.JSONException.class, () ->
                VodSpiderQuickJsRuntime.parseDanmakuItem("not-json"));
        assertThrows(org.json.JSONException.class, () ->
                VodSpiderQuickJsRuntime.parseDanmakuItem(" "));
    }

    @Test public void rejectsInvalidBinaryValuesAndOversizedBodies() {
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.requestBodyBytes(new JSONArray("[0,256]")));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.requestBodyBytes(new JSONArray("[1,1.5]")));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsRuntime.requestBodyBytes(new byte[4 * 1024 * 1024 + 1]));
    }
}
