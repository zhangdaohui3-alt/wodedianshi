package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class VodSpiderQuickJsModuleLoaderTest {
    private static final String ENTRY = "https://spider.example/modules/main.js";

    @Test public void resolvesRelativeImportsAgainstImporter() {
        assertEquals("https://spider.example/modules/lib/net.js",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(
                        ENTRY, "./lib/net.js", ENTRY));
    }

    @Test public void resolvesParentImportsWithoutLosingQueryOrPathCase() {
        assertEquals("https://spider.example/shared/Net.js",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(
                        "https://spider.example/modules/v1/main.js",
                        "../../shared/Net.js", ENTRY));
    }

    @Test public void retainsCatVodSdkSpecifierForExplicitHostResolution() {
        assertEquals("catvod",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "catvod", ENTRY));
        assertEquals("catvod/utils",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "catvod/utils", ENTRY));
    }

    @Test public void acceptsAbsoluteHttpModuleUrls() {
        assertEquals("https://cdn.example/Spider.mjs",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(
                        ENTRY, "https://cdn.example/Spider.mjs", ENTRY));
    }

    @Test public void rejectsNonHttpAndMalformedImports() {
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "file:///sdcard/spider.js", ENTRY));
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "javascript:alert(1)", ENTRY));
    }

    @Test public void rejectsEmptyModuleNames() {
        assertThrows(IllegalArgumentException.class, () ->
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "  ", ENTRY));
    }
}
