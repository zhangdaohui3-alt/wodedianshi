package com.wodedianshi.tv;

import android.content.Context;
import android.os.Build;

import androidx.javascriptengine.IsolateStartupParameters;
import androidx.javascriptengine.JavaScriptIsolate;
import androidx.javascriptengine.JavaScriptSandbox;

import java.io.InterruptedIOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Out-of-process isolated JavaScript evaluator for VOD extensions.
 *
 * This is AndroidX JavaScriptEngine, not QuickJS and not a complete CatVod host.
 * It exposes no Java objects, filesystem, app preferences, or direct network access.
 * A future Spider adapter must broker every host capability separately.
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
     * Opens one authorized execution session. ONCE authorization is consumed once here,
     * not once per lifecycle callback, so init/home/detail/player can share the same session.
     */
    public static Session openSession(Context context, String sourceId) throws Exception {
        if (context == null) throw new IllegalArgumentException("context is required");
        if (sourceId == null || sourceId.trim().isEmpty())
            throw new IllegalArgumentException("sourceId is required");
        if (!isSupported()) throw new UnsupportedOperationException(
                "isolated JavaScript sandbox requires Android 8.0+ and a supported WebView");

        JavaScriptIsolate isolate = null;
        try {
            synchronized (LOCK) {
                JavaScriptSandbox engine = obtainSandbox(context);
                if (!engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)
                        || !engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_TERMINATION)) {
                    throw new UnsupportedOperationException(
                            "WebView JavaScript sandbox lacks required heap/termination controls");
                }
                IsolateStartupParameters parameters = new IsolateStartupParameters();
                parameters.setMaxHeapSizeBytes(MAX_HEAP_BYTES);
                isolate = engine.createIsolate(parameters);
            }
            // Consume consent only after local capability checks and isolate creation succeed.
            if (!VodSpiderAuthorizationStore.consumeAuthorization(context, sourceId))
                throw new SecurityException("remote Spider execution is not authorized for this source");
            return new Session(isolate);
        } catch (Exception failure) {
            if (isolate != null) {
                try { isolate.close(); } catch (RuntimeException ignored) { }
            }
            throw failure;
        }
    }

    /**
     * Opens an isolated JS helper for a Java Spider whose parent JAR execution
     * has already consumed the user's explicit authorization. This does not
     * grant the JS isolate network, filesystem or app-object capabilities.
     */
    public static Session openAuthorizedSessionForJava(Context context) throws Exception {
        if (context == null) throw new IllegalArgumentException("context is required");
        if (!isSupported()) throw new UnsupportedOperationException(
                "isolated JavaScript sandbox requires Android 8.0+ and a supported WebView");
        synchronized (LOCK) {
            JavaScriptSandbox engine = obtainSandbox(context);
            if (!engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)
                    || !engine.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_TERMINATION))
                throw new UnsupportedOperationException("WebView JavaScript sandbox lacks required controls");
            IsolateStartupParameters parameters = new IsolateStartupParameters();
            parameters.setMaxHeapSizeBytes(MAX_HEAP_BYTES);
            return new Session(engine.createIsolate(parameters));
        }
    }

    /**
     * Backward-compatible one-shot helper. Multi-callback Spider implementations must use
     * openSession() and retain the returned Session for their entire lifecycle.
     */
    public static String evaluate(Context context, String sourceId, String script, long timeoutMs)
            throws Exception {
        try (Session session = openSession(context, sourceId)) {
            return session.evaluate(script, timeoutMs);
        }
    }

    public static final class Session implements AutoCloseable {
        private JavaScriptIsolate isolate;

        private Session(JavaScriptIsolate isolate) {
            this.isolate = isolate;
        }

        /** Multiple bounded evaluations share one authorization and one isolated JS heap. */
        public synchronized String evaluate(String script, long timeoutMs) throws Exception {
            JavaScriptIsolate current = isolate;
            if (current == null) throw new IllegalStateException("Spider session is closed");
            if (script == null || script.trim().isEmpty() || script.length() > MAX_SCRIPT_CHARS)
                throw new IllegalArgumentException("script is empty or exceeds the 512 KiB limit");
            if (timeoutMs < 100L || timeoutMs > 15000L)
                throw new IllegalArgumentException("execution timeout must be between 100 and 15000 ms");
            try {
                return current.evaluateJavaScriptAsync(script).get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException timeout) {
                close();
                throw new InterruptedIOException("remote JavaScript execution timed out; session terminated");
            } catch (ExecutionException failure) {
                Throwable cause = failure.getCause();
                if (cause instanceof Exception) throw (Exception) cause;
                throw new IllegalStateException("remote JavaScript execution failed", cause);
            }
        }

        @Override public synchronized void close() {
            JavaScriptIsolate current = isolate;
            isolate = null;
            if (current != null) {
                try { current.close(); } catch (RuntimeException ignored) { }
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
