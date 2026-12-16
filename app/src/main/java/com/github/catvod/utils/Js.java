package com.github.catvod.utils;

import android.content.Context;

import com.github.catvod.Runtime;
import com.wodedianshi.tv.VodSpiderJsSandbox;

import org.json.JSONObject;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Isolated JavaScript helper for Java Spider JARs; no host objects are injected. */
public final class Js implements AutoCloseable {
    private VodSpiderJsSandbox.Session session;
    private Exception unavailable;
    private volatile boolean closed;

    public Js() {
        try {
            Context context = Runtime.context();
            if (VodSpiderJsSandbox.isSupported())
                session = VodSpiderJsSandbox.openAuthorizedSessionForJava(context);
            else unavailable = new UnsupportedOperationException(
                    "此设备不支持 Java Spider 的隔离 JS helper");
        } catch (Exception failure) {
            unavailable = failure;
        }
    }

    public String eval(String source) throws Exception { return eval(source, "{}"); }

    public String eval(String source, String options) throws Exception {
        ensureOpen();
        int timeout = 8000;
        try { timeout = new JSONObject(options == null ? "{}" : options).optInt("timeout", 8000); }
        catch (Exception ignored) { }
        timeout = Math.max(100, Math.min(15000, timeout));
        if (session == null) throw new UnsupportedOperationException(
                "Java Spider JS helper unavailable", unavailable);
        return session.evaluate(source, timeout);
    }

    public CompletableFuture<String> evalAsync(String source, String options) {
        ensureOpen();
        return CompletableFuture.supplyAsync(() -> {
            try { return eval(source, options); }
            catch (Exception failure) { throw new CompletionException(failure); }
        });
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider JS helper is closed");
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (session != null) {
            session.close();
            session = null;
        }
    }
}
