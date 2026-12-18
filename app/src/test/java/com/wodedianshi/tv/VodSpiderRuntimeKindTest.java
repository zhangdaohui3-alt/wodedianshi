package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class VodSpiderRuntimeKindTest {
    @Test public void recognizesCatVodJavaClassNames() {
        assertEquals(VodSpiderRuntimeKind.JAVA_JAR, VodSpiderRuntimeKind.fromApi("csp_Example"));
        assertEquals(VodSpiderRuntimeKind.JAVA_JAR, VodSpiderRuntimeKind.fromApi("com.example.csp.Example"));
    }

    @Test public void recognizesQuickJsScriptReferences() {
        assertEquals(VodSpiderRuntimeKind.QUICKJS, VodSpiderRuntimeKind.fromApi("./demo.js"));
        assertEquals(VodSpiderRuntimeKind.QUICKJS, VodSpiderRuntimeKind.fromApi("../spiders/site.MJS?rev=2"));
    }

    @Test public void recognizesPythonScriptReferences() {
        assertEquals(VodSpiderRuntimeKind.PYTHON, VodSpiderRuntimeKind.fromApi("./demo.py"));
        assertEquals(VodSpiderRuntimeKind.PYTHON, VodSpiderRuntimeKind.fromApi("../spiders/site.PY#entry"));
    }

    @Test public void rejectsUnknownApiDeclarationsInsteadOfGuessingAnEngine() {
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi(null));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi(""));
        assertEquals(VodSpiderRuntimeKind.UNKNOWN, VodSpiderRuntimeKind.fromApi("./site.json"));
    }
}
