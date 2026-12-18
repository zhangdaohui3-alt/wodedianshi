package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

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

    @Test public void retainsCatVodSdkAndHostModuleSpecifiers() {
        assertEquals("catvod",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "catvod", ENTRY));
        assertEquals("catvod/utils",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "catvod/utils", ENTRY));
        assertEquals("catvod:host",
                VodSpiderQuickJsModuleLoader.normalizeModuleName(ENTRY, "catvod:host", ENTRY));
    }

    @Test public void bundledSdkProvidesSpiderContractAndHostImports() {
        String sdk = VodSpiderQuickJsModuleLoader.bundledCatVodSdkSource();
        assertTrue(sdk.contains("import host from 'catvod:host'"));
        assertTrue(sdk.contains("export class Spider"));
        assertTrue(sdk.contains("playerContent(flag, id, vipFlags)"));
        assertTrue(sdk.contains("searchContent(key, quick, pg"));
        assertTrue(sdk.contains("export default Spider"));
        assertTrue(sdk.contains("export const md5X"));
        assertTrue(sdk.contains("export const aesX"));
        assertTrue(sdk.contains("export const joinUrl"));
        assertTrue(sdk.contains("proxyUrl(params = {}, localOnly = true)"));
    }

    @Test public void hostModuleRequiresRuntimeInjection() {
        String host = VodSpiderQuickJsModuleLoader.bundledCatVodHostSource();
        assertTrue(host.contains("globalThis.__mytvCatVodHost"));
        assertTrue(host.contains("CatVod host was not injected"));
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
