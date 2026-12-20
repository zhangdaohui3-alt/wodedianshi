package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderQuickJsRuntimeTest {
    @Test public void recognizesOnlyRemoteJavascriptApis() {
        assertTrue(VodSpiderSessionManager.isQuickJsApi("https://example.invalid/spider.js"));
        assertTrue(VodSpiderSessionManager.isQuickJsApi("https://example.invalid/path/spider.js?v=2"));
        assertFalse(VodSpiderSessionManager.isQuickJsApi("csp_Demo"));
        assertFalse(VodSpiderSessionManager.isQuickJsApi("https://example.invalid/spider.py"));
        assertFalse(VodSpiderSessionManager.isQuickJsApi("./javascript/spider.js"));
    }

    @Test public void rewritesCatVodDefaultExportAndRemovesOnlyBuiltinImport() {
        String source = "import {Spider, page, link} from \"catvod\";\\n"
                + "export default class Demo extends Spider { homeContent(){ return {list: []}; } }";
        String transformed = VodSpiderQuickJsRuntime.transformSource(source);
        assertFalse(transformed.contains("import {Spider"));
        assertTrue(transformed.contains("globalThis.__MyTVSpiderClass = class Demo extends Spider"));
    }

    @Test public void rejectsExternalImportsInsteadOfSilentlyReturningEmptyData() {
        try {
            VodSpiderQuickJsRuntime.transformSource("import helper from './helper.js'; export default class Demo {}");
            fail("external module imports must not be silently ignored");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("外部模块导入"));
        }
    }

    @Test public void rejectsScriptsWithoutCatVodDefaultSpider() {
        try {
            VodSpiderQuickJsRuntime.transformSource("function notASpider() {}");
            fail("invalid Spider module must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("export default class"));
        }
    }
}
