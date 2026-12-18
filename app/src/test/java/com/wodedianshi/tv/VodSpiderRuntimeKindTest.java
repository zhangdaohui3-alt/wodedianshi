package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class VodSpiderRuntimeKindTest {
    @Test public void classifiesJavaClassEntrypoints() {
        assertEquals(VodSpiderRuntimeKind.JAVA_JAR, VodSpiderRuntimeKind.fromApi("csp_AppYsV2"));
        assertEquals(VodSpiderRuntimeKind.JAVA_JAR, VodSpiderRuntimeKind.fromApi("com.example.spider.Demo"));
    }
    @Test public void classifiesQuickJsEntrypointsCaseInsensitively() {
        assertEquals(VodSpiderRuntimeKind.QUICKJS, VodSpiderRuntimeKind.fromApi("./spider.js"));
        assertEquals(VodSpiderRuntimeKind.QUICKJS, VodSpiderRuntimeKind.fromApi("./Spider.MJS"));
        assertEquals(VodSpiderRuntimeKind.QUICKJS, VodSpiderRuntimeKind.fromApi("https://host/spider.js?v=3"));
        assertEquals(VodSpiderRuntimeKind.QUICKJS, VodSpiderRuntimeKind.fromApi("../js/main.mjs#entry"));
    }
    @Test public void classifiesPythonEntrypointsCaseInsensitively() {
        assertEquals(VodSpiderRuntimeKind.PYTHON, VodSpiderRuntimeKind.fromApi("./spider.py"));
        assertEquals(VodSpiderRuntimeKind.PYTHON, VodSpiderRuntimeKind.fromApi("https://host/SPIDER.PY?rev=2"));
    }
    @Test public void rejectsUnknownAndEmptyEntrypoints() {
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi(null));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi(" "));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi("https://host/spider.json"));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi("../bad-name.jsx"));
    }
}
