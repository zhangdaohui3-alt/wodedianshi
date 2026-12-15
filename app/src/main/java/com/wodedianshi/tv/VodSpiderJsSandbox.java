package com.wodedianshi.tv;

import android.content.Context;
import android.os.Build;

import androidx.javascriptengine.IsolateStartupParameters;
import androidx.javascriptengine.JavaScriptIsolate;
import androidx.javascriptengine.JavaScriptSandbox;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Minimal isolated JavaScript evaluator for VOD extensions.
 *
 * This deliberately exposes no Java objects, filesystem, app preferences, or direct network
 * access to remote code. TVBox/CatVod request and Spider compatibility APIs must be brokered
 * separately; this evaluator alone is not advertised as a complete Spider adapter.
 */
public final class VodSpiderJsSandbox {
    private static final Object LOCK = new Object();
    private static final long MAX_HEAP_BYTES = 16L * 1024L * 1024L;
    private static final int MAX_SCRIPT_CHARS = 512 * 1024;
    private static JavaScriptSandbox sandbox;

    private VodSpiderJsSandbox() {}

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= 26 && JavaScriptSandbox.isSupported();
    }

    /**
     * Evaluate a JavaScript expression that returns a String.
     * Requires heap limiting and isolate termination support; otherwise fails closed.
     */
    public static String evaluate(Context context, String sourceId, String script, long timeoutMs)
            throws Exception {
        if (context == null) throw new IllegalArgumentException("context is required");
        if (!isSupported()) throw new UnsupportedOperationException(
                "isolated JavaScript sandbox requires Android 8.0+ and a supported WebView");
        if (script == null || script.trim().isEmpty() || script.length() > MAX_SCRIPT_CHARS)
            throw new IllegalArgumentException("script is empty or exceeds the 512 KiB limit");
        if (timeoutMs < 100L || timeoutMs > 15000L)
            throw new IllegalArgumentException("execution timeout must be between 100 and 15000 ms");

        synchronized (LOCK) {
            JavaScriptIsolate isolate = null;
            try {
                JavaScriptSandbox engine = obtainSandbox(context);
                if (!engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)
                        || !engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_TERMINATION)) {
                    throw new UnsupportedOperationException(
                            "WebView JavaScript sandbox lacks required heap/termination controls");
                }
                IsolateStartupParameters parameters = new IsolateStartupParameters();
                parameters.setMaxHeapSizeBytes(MAX_HEAP_BYTES);
                isolate = engine.createIsolate(parameters);
                // Consume consent only after every local preflight succeeds, immediately before
                // remote code can begin. Failed device capability checks must not burn ONCE.
                if (!VodSpiderAuthorizationStore.consumeAuthorization(context, sourceId))
                    throw new SecurityException(
                            "remote Spider execution is not authorized for this source");
                return isolate.evaluateJavaScriptAsync(script).get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException timeout) {
                throw new java.io.InterruptedIOException("remote JavaScript execution timed out");
            } catch (ExecutionException failure) {
                Throwable cause = failure.getCause();
                if (cause instanceof Exception) throw (Exception) cause;
                throw new IllegalStateException("remote JavaScript execution failed", cause);
            } finally {
                if (isolate != null) {
                    try { isolate.close(); } catch (RuntimeException ignored) { }
                }
            }
        }
    }

    public static void close() {
        synchronized (LOCK) {
            if (sandbox != null) {
                try { sandbox.close(); } finally { sandbox = null; }
            }
        }
    }

    private static JavaScriptSandbox obtainSandbox(Context context) throws Exception {
        if (sandbox == null) {
            sandbox = JavaScriptSandbox.createConnectedInstanceAsync(
                    context.getApplicationContext()).get(10, TimeUnit.SECONDS);
        }
        return sandbox;
    }
}
