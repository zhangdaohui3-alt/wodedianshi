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
    @Test public void unsupportedMessagesDescribeTheActualRuntimeBoundary() {
        assertEquals("QuickJS Spider 必须通过会话管理器调用，不能作为 Java/JAR 直接加载",
                VodSpiderRuntimeKind.unsupportedMessage(VodSpiderRuntimeKind.QUICKJS));
        assertEquals("Python Spider 需要可访问的 HTTP(S) .py 入口和有效的 CatVod Spider 类",
                VodSpiderRuntimeKind.unsupportedMessage(VodSpiderRuntimeKind.PYTHON));
        assertEquals("Java/JAR Spider 运行时不可用",
                VodSpiderRuntimeKind.unsupportedMessage(VodSpiderRuntimeKind.JAVA_JAR));
    }
    @Test public void rejectsUnknownAndEmptyEntrypoints() {
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi(null));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi(" "));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi("https://host/spider.json"));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi("../bad-name.jsx"));
    }
}
