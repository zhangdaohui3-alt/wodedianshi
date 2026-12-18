package com.wodedianshi.tv;

import com.fongmi.quickjs.QuickJS;
import org.json.JSONArray;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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
        assertArrayEquals(new byte[]{0, (byte)255},
                VodSpiderQuickJsRuntime.requestBodyBytes(new QuickJS.Json("{\"base64\":\"AP8=\"}")));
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
