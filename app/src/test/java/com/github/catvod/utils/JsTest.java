package com.github.catvod.utils;

import com.fongmi.quickjs.QuickJS;
import org.junit.After;
import org.junit.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.*;

public class JsTest {
    @After public void resetRuntimeFixture() {
        QuickJS.reset();
    }

    @Test public void optionalNativeRuntimeKeepsApi23InstallableButRequiresApi24ForJs() {
        assertFalse(Js.isSupportedApi(23));
        assertTrue(Js.isSupportedApi(24));
        assertTrue(Js.isSupportedApi(28));
    }

    @Test public void evalUsesGlobalsAndConfiguredTimeoutAndClosesEngine() throws Exception {
        QuickJS.reset();
        Js js = new Js();
        assertEquals("42", js.eval("answer + 1", "{\"timeout\":1234,\"globals\":{\"answer\":41}}"));
        assertEquals(1234L, QuickJS.lastTimeoutMs);
        assertTrue(QuickJS.lastSource.contains("answer"));
        assertTrue(QuickJS.lastSource.contains("answer + 1"));
        assertEquals(1, QuickJS.closeCount.get());
        js.close();
        assertEquals(1, QuickJS.closeCount.get());
    }

    @Test public void evalUsesDefaultTimeoutAndAsyncEntryPoint() throws Exception {
        QuickJS.reset();
        Js js = new Js();
        assertEquals("42", js.evalAsync("6 * 7", "{}").get(3, TimeUnit.SECONDS));
        assertEquals(5000L, QuickJS.lastTimeoutMs);
        assertEquals(1, QuickJS.closeCount.get());
        js.close();
    }


    @Test public void evalSerializesPromiseResultsForAsyncSpiderMethods() throws Exception {
        QuickJS.reset();
        Js js = new Js();
        assertEquals("42", js.evalAsync("Promise.resolve(6 * 7)", "{}")
                .get(3, TimeUnit.SECONDS));
        assertTrue(QuickJS.lastSource.contains("Promise.resolve(__v).then"));
        assertFalse(QuickJS.lastSource.contains("Spider eval does not accept Promise results"));
        assertEquals(1, QuickJS.closeCount.get());
        js.close();
    }

    @Test public void pendingPromiseCannotBlockSpiderCallerForever() throws Exception {
        QuickJS.reset();
        QuickJS.neverComplete = true;
        Js js = new Js();
        try {
            js.eval("new Promise(function(){})", "{\"timeout\":10}");
            fail("a never-settling Promise must time out");
        } catch (TimeoutException expected) {
            assertTrue(QuickJS.lastFuture.isCancelled());
        } finally {
            js.close();
        }
        assertEquals(1, QuickJS.closeCount.get());
    }


    @Test public void cancelingAsyncEvaluationCancelsPromiseAndClosesEngine() throws Exception {
        QuickJS.reset();
        QuickJS.neverComplete = true;
        Js js = new Js();
        java.util.concurrent.CompletableFuture<String> pending =
                js.evalAsync("new Promise(function(){})", "{\"timeout\":30000}");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (QuickJS.lastFuture == null && System.nanoTime() < deadline) Thread.yield();
        assertNotNull(QuickJS.lastFuture);
        assertTrue(pending.cancel(true));
        long closeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (QuickJS.closeCount.get() == 0 && System.nanoTime() < closeDeadline) Thread.yield();
        assertTrue("underlying Promise must be cancelled", QuickJS.lastFuture.isCancelled());
        assertEquals(1, QuickJS.closeCount.get());
        js.close();
    }

    @Test public void closingHelperCancelsQueuedAndRunningAsyncEvaluations() throws Exception {
        QuickJS.reset();
        QuickJS.neverComplete = true;
        Js js = new Js();
        java.util.concurrent.CompletableFuture<String> pending =
                js.evalAsync("new Promise(function(){})", "{\"timeout\":30000}");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (QuickJS.lastFuture == null && System.nanoTime() < deadline) Thread.yield();
        assertNotNull(QuickJS.lastFuture);
        js.close();
        long closeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while ((!pending.isDone() || !QuickJS.lastFuture.isCancelled()
                || QuickJS.closeCount.get() == 0) && System.nanoTime() < closeDeadline) Thread.yield();
        assertTrue(pending.isCancelled() || pending.isCompletedExceptionally());
        assertTrue("native evaluation future must observe interruption", QuickJS.lastFuture.isCancelled());
        assertEquals(1, QuickJS.closeCount.get());
        assertNotNull(QuickJS.closeThreadName);
        assertTrue("native QuickJS close must run on its evaluation owner thread",
                QuickJS.closeThreadName.startsWith("MyTV-Spider-JS-"));
    }

    @Test public void closeRejectsSubsequentEvaluations() throws Exception {
        Js js = new Js();
        js.close();
        try {
            js.eval("1");
            fail("closed Spider JS helper must reject evaluation");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("closed"));
        }
    }

    @Test public void malformedOptionsAreRejectedBeforeRuntimeCreation() throws Exception {
        QuickJS.reset();
        Js js = new Js();
        try {
            js.eval("1", "not-json");
            fail("malformed options must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("JSON object"));
        }
        assertEquals(0, QuickJS.closeCount.get());
        js.close();
    }
}
