package com.github.catvod.utils;

import android.os.Looper;
import com.github.catvod.Runtime;
import org.json.JSONObject;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/** CatVod-compatible blocking dialog facade backed by MyTV's native TV dialog. */
public final class Dialog implements AutoCloseable {
    private final Set<CompletableFuture<String>> requests = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public JSONObject show(JSONObject options) throws Exception { return show(options, null); }

    public JSONObject show(JSONObject options, Callback callback) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException("Dialog.show requires a worker thread");
        if (options == null) throw new IllegalArgumentException("Dialog options are required");
        if (closed) throw new IllegalStateException("Dialog owner is closed");
        if (callback != null)
            throw new UnsupportedOperationException("Dynamic Dialog callbacks are not yet supported by the MyTV host");
        CompletableFuture<String> source = Runtime.dialog(options.toString(), null);
        requests.add(source);
        source.whenComplete((value, error) -> requests.remove(source));
        if (closed) source.cancel(true);
        try {
            String value = source.get();
            return value == null ? null : new JSONObject(value);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw error;
        } catch (ExecutionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException(cause);
        } finally {
            if (!source.isDone()) source.cancel(true);
        }
    }

    @Override public void close() {
        closed = true;
        for (CompletableFuture<String> request : requests) request.cancel(true);
    }

    public interface Callback { JSONObject onAction(JSONObject event) throws Exception; }
}
