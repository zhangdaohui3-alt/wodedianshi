package com.wodedianshi.tv;

import org.junit.Test;

import java.lang.reflect.Method;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.json.JSONObject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VodSpiderJavaRuntimeTest {
    public static final class Fixture extends com.github.catvod.crawler.Spider {
        public String search(String key, boolean quick) { return "legacy"; }
        public String search(String key, boolean quick, String page) { return page; }
        public String category(String id, String page, boolean filter, HashMap<String, String> extend) {
            return page;
        }
        public void destroy() { }
        public String liveContent(String url) { return url; }
        @Override public Object[] proxy(Map<String, String> params) {
            return new Object[]{404, "text/plain", ""};
        }
        @Override public AutoCloseable danmaku(String id, Consumer<JSONObject> emit) {
            return () -> { };
        }
    }

    public static final class LegacyOptionalHookFixture {
        public boolean manualVideoCheck() { return true; }
        public boolean isVideoFormat(String url) { return url != null && url.endsWith(".m3u8"); }
    }

    public static final class OverloadedCompatibilityFixture {
        public String choose(Object value) { return "object"; }
        public String choose(CharSequence value) { return "sequence"; }
        public String choose(String value) { return "string"; }
        public String collection(java.util.Collection<String> value) { return "collection"; }
        public String collection(List<String> value) { return "list"; }
    }

    public static final class MinimalLegacySpiderFixture { }

    @Test public void absentOptionalVideoHooksUseSafeDefaults() throws Exception {
        MinimalLegacySpiderFixture fixture = new MinimalLegacySpiderFixture();
        assertFalse(VodSpiderJavaRuntime.invokeOptionalBoolean(fixture, "manualVideoCheck"));
        assertFalse(VodSpiderJavaRuntime.invokeOptionalBoolean(fixture,
                "isVideoFormat", "https://example.invalid/video.m3u8"));
    }

    @Test public void implementedOptionalVideoHooksAreInvoked() throws Exception {
        LegacyOptionalHookFixture fixture = new LegacyOptionalHookFixture();
        assertTrue(VodSpiderJavaRuntime.invokeOptionalBoolean(fixture, "manualVideoCheck"));
        assertTrue(VodSpiderJavaRuntime.invokeOptionalBoolean(fixture,
                "isVideoFormat", "https://example.invalid/video.m3u8"));
        assertFalse(VodSpiderJavaRuntime.invokeOptionalBoolean(fixture,
                "isVideoFormat", "https://example.invalid/page.html"));
    }

    @Test public void acceptsQualifiedAndDefaultPackageClassNames() {
        assertTrue(VodSpiderJavaRuntime.isValidClassName("csp_AppYsV2"));
        assertTrue(VodSpiderJavaRuntime.isValidClassName("com.example.spider.CatVod"));
        assertEquals("com.github.catvod.spider.AppYsV2",
                VodSpiderJavaRuntime.resolveCatVodClassName("csp_AppYsV2"));
        assertEquals("com.example.spider.CatVod",
                VodSpiderJavaRuntime.resolveCatVodClassName("com.example.spider.CatVod"));
        assertFalse(VodSpiderJavaRuntime.isValidClassName("https://host/spider.jar"));
        assertFalse(VodSpiderJavaRuntime.isValidClassName("com.example.Bad-Class"));
        assertFalse(VodSpiderJavaRuntime.isValidClassName("../escape"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyCatVodClassSuffix() {
        VodSpiderJavaRuntime.resolveCatVodClassName("csp_");
    }


    @Test public void choosesMostSpecificOverloadEvenForNullArguments() throws Exception {
        Method method = VodSpiderJavaRuntime.findMethod(OverloadedCompatibilityFixture.class,
                "choose", new Object[]{null}, true);
        assertNotNull(method);
        assertEquals(String.class, method.getParameterTypes()[0]);
    }

    @Test public void choosesNarrowestAssignableCollectionOverload() throws Exception {
        Method method = VodSpiderJavaRuntime.findMethod(OverloadedCompatibilityFixture.class,
                "collection", new Object[]{new ArrayList<String>()}, true);
        assertNotNull(method);
        assertEquals(List.class, method.getParameterTypes()[0]);
    }

    @Test public void choosesPagedSearchOverLegacyOverload() throws Exception {
        Method method = VodSpiderJavaRuntime.findMethod(Fixture.class, "search",
                new Object[]{"movie", true, "2"}, true);
        assertNotNull(method);
        assertEquals(3, method.getParameterTypes().length);
    }

    public static final class StaticProxyFixture {
        public static Object proxy(Map<String, String> params) { return params; }
        public Object proxy(String wrongType) { return wrongType; }
    }

    @Test public void retriesStaticProxyOnlyForDefaultNotFoundResponse() {
        assertTrue(VodSpiderJavaRuntime.isProxyNotFound(new Object[]{404, "text/plain", ""}));
        assertFalse(VodSpiderJavaRuntime.isProxyNotFound(new Object[]{200, "video/mp2t", ""}));
        assertFalse(VodSpiderJavaRuntime.isProxyNotFound(new Object[]{500, "text/plain", ""}));
    }

    @Test public void findsOnlyCompatibleStaticProxyEntry() {
        Method method = VodSpiderJavaRuntime.findStaticMethod(StaticProxyFixture.class,
                "proxy", new Object[]{new HashMap<String, String>()});
        assertNotNull(method);
        assertTrue(java.lang.reflect.Modifier.isStatic(method.getModifiers()));
        assertEquals(Map.class, method.getParameterTypes()[0]);
        Method live = null;
        try {
            live = VodSpiderJavaRuntime.findMethod(Fixture.class, "liveContent",
                    new Object[]{"https://example.invalid/live.m3u8"}, true);
        } catch (NoSuchMethodException impossible) {
            throw new AssertionError(impossible);
        }
        assertNotNull(live);
    }

    @Test public void exposesCatVodLiveDanmakuSignatureAndAutoCloseableResult() throws Exception {
        Method method = VodSpiderJavaRuntime.findMethod(Fixture.class, "danmaku",
                new Object[]{"episode-1", (Consumer<JSONObject>) item -> { }}, true);
        assertNotNull(method);
        assertEquals(AutoCloseable.class, method.getReturnType());
        assertEquals(Consumer.class, method.getParameterTypes()[1]);
        assertNotNull(new Fixture().danmaku("episode-1", item -> { }));
    }

    @Test public void resolvesCatVodCollectionInterfaces() throws Exception {
        List<String> ids = new ArrayList<>();
        HashMap<String, String> filters = new HashMap<>();
        Method detail = VodSpiderJavaRuntime.findMethod(Fixture.class, "destroy", new Object[0], true);
        Method category = VodSpiderJavaRuntime.findMethod(Fixture.class, "category",
                new Object[]{"1", "2", true, filters}, true);
        assertNotNull(detail);
        assertNotNull(category);
        assertEquals(HashMap.class, category.getParameterTypes()[3]);
    }


    @Test public void closeProxyKeyFallbackUsesApi23CompatibleCollectionIteration() {
        String key = VodSpiderJavaRuntime.firstRegisteredSiteKey();
        assertTrue(key == null || !key.trim().isEmpty());
    }

    @Test public void jarLockIsStablePerKeyWithoutApi24MapHelpers() {
        Object first = VodSpiderJavaRuntime.jarLock("jar-a");
        assertNotNull(first);
        assertTrue(first == VodSpiderJavaRuntime.jarLock("jar-a"));
        assertFalse(first == VodSpiderJavaRuntime.jarLock("jar-b"));
    }

    @Test public void sameJarBytesReuseStableContentAddress() {
        byte[] jar = new byte[]{'P', 'K', 3, 4, 1, 2, 3};
        assertEquals(VodSpiderSessionManager.jarFileName(jar),
                VodSpiderSessionManager.jarFileName(jar.clone()));
    }

    @Test public void changedJarBytesGetDifferentInstallPath() {
        byte[] first = new byte[]{'P', 'K', 3, 4, 1, 2, 3};
        byte[] updated = new byte[]{'P', 'K', 3, 4, 1, 2, 4};
        assertFalse(VodSpiderSessionManager.jarFileName(first).equals(
                VodSpiderSessionManager.jarFileName(updated)));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonJarContentAddressInput() {
        VodSpiderSessionManager.jarFileName(new byte[]{1, 2, 3, 4});
    }

    @Test public void contentAddressedJarFileIsReusedOnlyForExactBytes() throws Exception {
        File file = File.createTempFile("spider-immutable-", ".jar");
        byte[] original = new byte[]{'P', 'K', 3, 4, 1, 2, 3};
        try {
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(original);
            }
            assertTrue(VodSpiderJavaRuntime.fileMatches(file, original));
            assertFalse(VodSpiderJavaRuntime.fileMatches(file,
                    new byte[]{'P', 'K', 3, 4, 1, 2, 4}));
            assertFalse(VodSpiderJavaRuntime.fileMatches(file,
                    new byte[]{'P', 'K'}));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
