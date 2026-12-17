package com.github.catvod.utils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * CatVod JavaScript helper backed by the upstream QuickJS-NG wrapper when that
 * runtime is packaged by the host application.
 *
 * Reflection deliberately keeps the main APK buildable on API 23 without
 * forcing the QuickJS AAR's API-24 manifest requirement onto the application.
 * This class supplies the evaluation primitive only; Spider module loading and
 * CatVod host bindings must be installed by the runtime integration layer.
 */
public final class Js implements AutoCloseable {
    private static final String QUICK_JS_CLASS = "com.fongmi.quickjs.QuickJS";

    private volatile boolean closed;
    private Object engine;
    private Method evaluateMethod;
    private Method closeMethod;

    public Js() { }

    public String eval(String source) throws Exception {
        return eval(source, "{}");
    }

    public synchronized String eval(String source, String options) throws Exception {
        ensureOpen();
        if (source == null) throw new IllegalArgumentException("JavaScript source is null");
        ensureEngine();
        try {
            Object pending = evaluateMethod.invoke(engine, source);
            Object value = pending instanceof Future
                    ? ((Future<?>) pending).get()
                    : pending;
            return value == null ? "" : String.valueOf(value);
        } catch (InvocationTargetException failure) {
            throw asException(failure.getCause());
        } catch (ExecutionException failure) {
            throw asException(failure.getCause());
        }
    }

    public CompletableFuture<String> evalAsync(String source, String options) {
        ensureOpen();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return eval(source, options);
            } catch (Exception failure) {
                throw new CompletionException(failure);
            }
        });
    }

    private void ensureEngine() throws Exception {
        if (engine != null) return;
        final Class<?> type;
        try {
            type = Class.forName(QUICK_JS_CLASS);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(
                    "QuickJS-NG runtime is not packaged; JavaScript Spider execution is unavailable",
                    missing);
        }
        try {
            engine = type.getConstructor().newInstance();
            evaluateMethod = type.getMethod("evaluate", String.class);
            closeMethod = type.getMethod("close");
        } catch (ReflectiveOperationException incompatible) {
            engine = null;
            throw new IllegalStateException(
                    "Packaged QuickJS runtime does not expose the supported CatVod API",
                    incompatible);
        }
    }

    private static Exception asException(Throwable failure) {
        if (failure instanceof Exception) return (Exception) failure;
        return new RuntimeException(failure);
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider JS helper is closed");
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (engine == null || closeMethod == null) return;
        try {
            closeMethod.invoke(engine);
        } catch (ReflectiveOperationException ignored) {
            // Closing is best-effort; the helper is permanently closed either way.
        } finally {
            engine = null;
            evaluateMethod = null;
            closeMethod = null;
        }
    }
}
