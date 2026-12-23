package com.github.catvod.utils;

import android.os.Looper;
import com.github.catvod.Runtime;
import org.json.JSONObject;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;

/** CatVod-compatible blocking facade; callback code runs on the Spider worker, never the UI thread. */
public final class Dialog implements AutoCloseable {
    private final Set<CompletableFuture<String>> requests = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public JSONObject show(JSONObject options) throws Exception { return show(options, null); }

    public JSONObject show(JSONObject options, Callback callback) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException("Dialog.show requires a worker thread");
        if (options == null) throw new IllegalArgumentException("Dialog options are required");
        if (closed) throw new IllegalStateException("Dialog owner is closed");
        BlockingQueue<Runnable> actions = new LinkedBlockingQueue<>();
        CompletableFuture<String> source = Runtime.dialog(options.toString(),
                callback == null ? null : event -> enqueue(actions, callback, event));
        requests.add(source);
        source.whenComplete((value, error) -> {
            requests.remove(source);
            actions.offer(() -> {});
        });
        if (closed) source.cancel(true);
        try {
            while (!source.isDone()) {
                Runnable action = actions.take();
                if (!source.isDone()) action.run();
            }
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

    private CompletableFuture<String> enqueue(BlockingQueue<Runnable> actions,
                                               Callback callback, String event) {
        CompletableFuture<String> result = new CompletableFuture<>();
        actions.offer(() -> {
            if (result.isDone()) return;
            try {
                JSONObject update = callback.onAction(new JSONObject(event));
                result.complete(update == null ? null : update.toString());
            } catch (Exception | Error failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    @Override public void close() {
        closed = true;
        for (CompletableFuture<String> request : requests) request.cancel(true);
    }

    public interface Callback { JSONObject onAction(JSONObject event) throws Exception; }
}
