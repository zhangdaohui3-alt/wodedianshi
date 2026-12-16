package com.github.catvod.utils;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * CatVod Java API compatibility surface.
 *
 * The previous AndroidX isolate implementation was removed because it was not
 * the QuickJS runtime required by CatVod and could not execute real JS Spider
 * modules. Keep the Java ABI surface so Java Spider JARs still link, but fail
 * explicitly until the paired upstream QuickJS runtime is integrated.
 */
public final class Js implements AutoCloseable {
    private volatile boolean closed;

    public Js() { }

    public String eval(String source) throws Exception {
        return eval(source, "{}");
    }

    public String eval(String source, String options) throws Exception {
        ensureOpen();
        throw new UnsupportedOperationException(
                "CatVod JavaScript helper requires the upstream QuickJS runtime; "
                        + "this build does not provide a compatible JS engine");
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

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider JS helper is closed");
    }

    @Override public void close() {
        closed = true;
    }
}
