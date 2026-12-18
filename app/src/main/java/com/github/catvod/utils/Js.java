package com.github.catvod.utils;

import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * CatVod's short-script helper backed by the paired QuickJS-NG runtime.
 *
 * A fresh engine is used for every evaluation to keep globals and side effects
 * isolated. Reflection keeps the main APK's API-23 manifest independent from
 * the optional QuickJS native package (whose upstream AAR requires API 24).
 */
public final class Js implements AutoCloseable {
    private static final String QUICK_JS_CLASS = "com.fongmi.quickjs.QuickJS";
    private static final long DEFAULT_TIMEOUT_MS = 5000L;
    private static final long MAX_TIMEOUT_MS = 60000L;

    private static final ThreadPoolExecutor EVAL_EXECUTOR = new ThreadPoolExecutor(
            2, 2, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(64),
            new ThreadFactory() {
                private final java.util.concurrent.atomic.AtomicInteger next =
                        new java.util.concurrent.atomic.AtomicInteger();
                @Override public Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "MyTV-Spider-JS-" + next.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                }
            }, new ThreadPoolExecutor.AbortPolicy());

    private final Set<Object> activeEngines = Collections.newSetFromMap(new ConcurrentHashMap<Object, Boolean>());
    private final Set<Future<?>> activeEvaluations = Collections.newSetFromMap(new ConcurrentHashMap<Future<?>, Boolean>());
    // Track native Promise futures separately: cancelling the executor task can race
    // with evaluateTimed() returning, before Future.get() starts waiting on the Promise.
    private final Set<Future<?>> activePending = Collections.newSetFromMap(new ConcurrentHashMap<Future<?>, Boolean>());
    private volatile boolean closed;

    public Js() { }

    public String eval(String source) throws Exception {
        return eval(source, "{}");
    }

    public String eval(String source, String options) throws Exception {
        ensureOpen();
        if (source == null) throw new IllegalArgumentException("JavaScript source is null");
        EvalOptions parsed = EvalOptions.parse(options);
        Object engine = createEngine();
        activeEngines.add(engine);
        if (closed) {
            if (activeEngines.remove(engine)) closeEngine(engine);
            throw new IllegalStateException("Spider JS helper is closed");
        }
        Object pending = null;
        try {
            Method evaluateTimed = engine.getClass().getMethod(
                    "evaluateTimed", long.class, String.class, String.class);
            String wrapped = wrap(source, parsed.globalsJson);
            pending = evaluateTimed.invoke(engine, parsed.timeoutMs, wrapped, "<catvod-js>");
            if (pending instanceof Future) {
                Future<?> pendingFuture = (Future<?>) pending;
                activePending.add(pendingFuture);
                // close() may have run while the native evaluate call was returning.
                if (closed) pendingFuture.cancel(true);
            }
            Object value = pending instanceof Future
                    ? ((Future<?>) pending).get(parsed.timeoutMs + 1000L, TimeUnit.MILLISECONDS) : pending;
            if (!(value instanceof String))
                throw new IllegalStateException("QuickJS eval did not return a JSON string");
            return (String) value;
        } catch (InvocationTargetException failure) {
            throw asException(failure.getCause());
        } catch (TimeoutException timeout) {
            if (pending instanceof Future) ((Future<?>) pending).cancel(true);
            throw timeout;
        } catch (ExecutionException failure) {
            throw asException(failure.getCause());
        } catch (InterruptedException interrupted) {
            if (pending instanceof Future) ((Future<?>) pending).cancel(true);
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (NoSuchMethodException incompatible) {
            throw new IllegalStateException(
                    "Packaged QuickJS runtime lacks the timed evaluation API", incompatible);
        } finally {
            if (pending instanceof Future) activePending.remove((Future<?>) pending);
            if (activeEngines.remove(engine)) closeEngine(engine);
        }
    }

    public CompletableFuture<String> evalAsync(String source, String options) {
        ensureOpen();
        final CompletableFuture<String> result = new CompletableFuture<>();
        FutureTask<Void> task = new FutureTask<Void>(() -> {
            try {
                result.complete(eval(source, options));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
            return null;
        }) {
            @Override protected void done() {
                activeEvaluations.remove(this);
                if (isCancelled()) {
                    EVAL_EXECUTOR.remove(this);
                    result.cancel(false);
                }
            }
        };
        activeEvaluations.add(task);
        result.whenComplete((value, failure) -> {
            if (result.isCancelled()) task.cancel(true);
        });
        if (closed) {
            task.cancel(true);
            result.completeExceptionally(new IllegalStateException("Spider JS helper is closed"));
            return result;
        }
        try {
            EVAL_EXECUTOR.execute(task);
        } catch (RejectedExecutionException overloaded) {
            activeEvaluations.remove(task);
            result.completeExceptionally(overloaded);
        }
        return result;
    }

    static boolean isSupportedApi(int apiLevel) {
        return apiLevel >= 24;
    }

    private static Object createEngine() throws Exception {
        // The matched upstream native AAR declares API 24. Keep the host APK at
        // API 23, but never attempt to load that native runtime on API 23.
        if (Build.VERSION.SDK_INT > 0 && !isSupportedApi(Build.VERSION.SDK_INT)) {
            throw new IllegalStateException(
                    "QuickJS-NG Spider runtime requires Android API 24 or newer; Java/CMS sources remain available");
        }
        final Class<?> type;
        try {
            type = Class.forName(QUICK_JS_CLASS);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(
                    "QuickJS-NG runtime is not packaged; JavaScript Spider execution is unavailable",
                    missing);
        }
        try {
            return type.getConstructor().newInstance();
        } catch (ReflectiveOperationException incompatible) {
            throw new IllegalStateException("Cannot construct the packaged QuickJS runtime", incompatible);
        }
    }

    private static String wrap(String source, String globalsJson) {
        // Both payloads are encoded as JS string literals; provider text is never
        // concatenated as executable JavaScript outside the explicit eval call.
        StringBuilder script = new StringBuilder(256 + source.length());
        script.append("(function(){")
                .append("var __g=JSON.parse(").append(JSONObject.quote(globalsJson)).append(");")
                .append("Object.keys(__g).forEach(function(k){if(k!=='md5X')globalThis[k]=__g[k];});")
                .append("var __v=eval(").append(JSONObject.quote(source)).append(");")
                .append("return Promise.resolve(__v).then(function(__resolved){")
                .append("if(__resolved===undefined||typeof __resolved==='function'||typeof __resolved==='bigint')")
                .append("throw new TypeError('Spider eval result is not JSON serializable');")
                .append("var __s=JSON.stringify(__resolved,function(k,v){")
                .append("return typeof v==='number'&&!isFinite(v)?null:v;});")
                .append("if(typeof __s!=='string')throw new TypeError('Spider eval result is not JSON serializable');")
                .append("return __s;});})()");
        return script.toString();
    }

    private static Exception asException(Throwable failure) {
        if (failure instanceof Exception) return (Exception) failure;
        return new RuntimeException(failure);
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider JS helper is closed");
    }

    private static void closeEngine(Object engine) {
        try {
            engine.getClass().getMethod("close").invoke(engine);
        } catch (ReflectiveOperationException ignored) {
            // Engine cleanup is best-effort after a completed or cancelled evaluation.
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (Future<?> evaluation : activeEvaluations) evaluation.cancel(true);
        activeEvaluations.clear();
        // Cancel the native Promise itself as well as its executor wrapper. This
        // closes the race where close() interrupts before evaluateTimed returns.
        for (Future<?> pending : activePending) pending.cancel(true);
        // QuickJS owns a dedicated runtime thread. Cancellation may be requested
        // cross-thread, but close() must run on the evaluation owner in eval()'s
        // finally block; closing here races native execution and can corrupt teardown.
        for (Object engine : activeEngines) {
            try {
                engine.getClass().getMethod("cancelPending").invoke(engine);
            } catch (ReflectiveOperationException ignored) {
                // The interrupted FutureTask still releases the engine in eval()'s finally.
            }
        }
    }

    private static final class EvalOptions {
        final long timeoutMs;
        final String globalsJson;

        private EvalOptions(long timeoutMs, String globalsJson) {
            this.timeoutMs = timeoutMs;
            this.globalsJson = globalsJson;
        }

        static EvalOptions parse(String raw) {
            try {
                JSONObject options = new JSONObject(raw == null || raw.trim().isEmpty() ? "{}" : raw);
                long timeout = options.optLong("timeout", DEFAULT_TIMEOUT_MS);
                if (timeout <= 0L) timeout = DEFAULT_TIMEOUT_MS;
                timeout = Math.min(timeout, MAX_TIMEOUT_MS);
                JSONObject globals = options.optJSONObject("globals");
                return new EvalOptions(timeout, globals == null ? "{}" : globals.toString());
            } catch (JSONException invalid) {
                throw new IllegalArgumentException("Spider eval options must be a JSON object", invalid);
            }
        }
    }
}
