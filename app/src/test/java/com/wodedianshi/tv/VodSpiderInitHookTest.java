package com.wodedianshi.tv;

import android.content.Context;

import com.github.catvod.spider.Init;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class VodSpiderInitHookTest {
    @Test public void invokesOptionalStaticInitWithApplicationContext() throws Exception {
        Init.receivedContext = null;
        Init.called = false;
        Init.fail = false;
        Context context = null;

        VodSpiderJavaRuntime.invokeOptionalInit(
                VodSpiderInitHookTest.class.getClassLoader(), context);

        assertTrue(Init.called);
    }

    @Test public void initializesSameJarRevisionOnlyOnce() throws Exception {
        Init.called = false;
        Init.callCount = 0;
        String jarRevision = "fixture-jar-revision-" + System.nanoTime();

        VodSpiderJavaRuntime.initializeJarOnce(
                jarRevision, getClass().getClassLoader(), null);
        VodSpiderJavaRuntime.initializeJarOnce(
                jarRevision, getClass().getClassLoader(), null);

        assertTrue(Init.called);
        assertEquals(1, Init.callCount);
    }

    @Test public void missingOptionalInitClassIsAllowed() throws Exception {
        ClassLoader withoutInit = new ClassLoader(VodSpiderInitHookTest.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve)
                    throws ClassNotFoundException {
                if ("com.github.catvod.spider.Init".equals(name)) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };

        VodSpiderJavaRuntime.invokeOptionalInit(withoutInit, null);
    }

    @Test public void initFailureStopsSpiderLoading() throws Exception {
        Init.fail = true;
        try {
            VodSpiderJavaRuntime.invokeOptionalInit(
                    VodSpiderInitHookTest.class.getClassLoader(), null);
            fail("A broken JAR bootstrap must not be silently ignored");
        } catch (IllegalStateException expected) {
            assertEquals("fixture init failure", expected.getMessage());
        } finally {
            Init.fail = false;
        }
    }
}
