package com.github.catvod.net;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * CatVod-compatible persistent WebSocket handle.
 *
 * Callbacks are delivered on OkHttp's callback thread. The owner Net closes
 * every handle when its Spider or isolated session is destroyed.
 */
public final class NetSocket implements AutoCloseable {
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "MyTV Spider WebSocket timer");
        thread.setDaemon(true);
        return thread;
    });

    public static final class Event {
        public final String type;
        public final int code;
        public final String reason;
        public final String error;
        public final boolean binary;
        public final Object content;

        Event(String type, int code, String reason, String error, boolean binary, Object content) {
            this.type = type;
            this.code = code;
            this.reason = reason;
            this.error = error;
            this.binary = binary;
            this.content = content;
        }
    }

    private final OkHttpClient client;
    private final String url;
    private final Map<String, String> headers;
    private final String initialData;
    private final long idleMs;
    private final boolean reconnect;
    private final BiConsumer<NetSocket, Event> callback;
    private final Runnable onClosed;
    private final AtomicBoolean stopped = new AtomicBoolean();
    private volatile WebSocket socket;
    private volatile ScheduledFuture<?> retryTask;
    private volatile ScheduledFuture<?> idleTask;
    private volatile ScheduledFuture<?> stableTask;
    private volatile long retryDelayMs = 1000L;
    private volatile boolean opened;

    NetSocket(OkHttpClient client, String url, Map<String, String> headers,
              String initialData, long idleMs, boolean reconnect,
              BiConsumer<NetSocket, Event> callback, Runnable onClosed) {
        this.client = client;
        this.url = normalizeUrl(url);
        this.headers = headers;
        this.initialData = initialData;
        this.idleMs = Math.max(0L, idleMs);
        this.reconnect = reconnect;
        this.callback = callback;
        this.onClosed = onClosed;
        connect();
    }

    private static String normalizeUrl(String value) {
        if (value == null) throw new IllegalArgumentException("WebSocket URL is required");
        if (value.startsWith("https://")) return "wss://" + value.substring(8);
        if (value.startsWith("http://")) return "ws://" + value.substring(7);
        if (value.startsWith("ws://") || value.startsWith("wss://")) return value;
        throw new IllegalArgumentException("WebSocket URL must use ws, wss, http or https");
    }

    private void connect() {
        if (stopped.get()) return;
        Request.Builder request = new Request.Builder().url(url);
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (header.getKey() != null && header.getValue() != null)
                request.header(header.getKey(), header.getValue());
        }
        opened = false;
        socket = client.newWebSocket(request.build(), new WebSocketListener() {
            @Override public void onOpen(WebSocket webSocket, Response response) {
                if (stopped.get()) { webSocket.cancel(); return; }
                opened = true;
                retryDelayMs = 1000L;
                emit(new Event("open", response.code(), response.message(), null, false, null));
                if (initialData != null && !initialData.isEmpty()) webSocket.send(initialData);
                armIdle();
                cancel(stableTask);
                stableTask = TIMER.schedule(() -> retryDelayMs = 1000L, 30, TimeUnit.SECONDS);
            }

            @Override public void onMessage(WebSocket webSocket, String text) {
                if (stopped.get()) return;
                armIdle();
                emit(new Event("message", 101, null, null, false, text));
            }

            @Override public void onMessage(WebSocket webSocket, ByteString bytes) {
                if (stopped.get()) return;
                armIdle();
                emit(new Event("message", 101, null, null, true, bytes.toByteArray()));
            }

            @Override public void onClosing(WebSocket webSocket, int code, String reason) {
                webSocket.close(code, reason);
            }

            @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                clearTimers();
                if (!stopped.get()) finishOrRetry(code, reason, null);
            }

            @Override public void onFailure(WebSocket webSocket, Throwable failure, Response response) {
                clearTimers();
                if (stopped.get()) return;
                int code = response == null ? 0 : response.code();
                finishOrRetry(code, response == null ? null : response.message(), failure);
            }
        });
    }

    private void armIdle() {
        if (idleMs <= 0 || stopped.get()) return;
        cancel(idleTask);
        idleTask = TIMER.schedule(() -> {
            WebSocket current = socket;
            if (current != null) current.cancel();
            if (!stopped.get()) finishOrRetry(408, "WebSocket idle timeout", new IOException("WebSocket idle timeout"));
        }, idleMs, TimeUnit.MILLISECONDS);
    }

    private void finishOrRetry(int code, String reason, Throwable failure) {
        if (stopped.get()) return;
        if (reconnect && retryable(code, failure)) {
            long delay = retryDelayMs;
            retryDelayMs = Math.min(30000L, retryDelayMs * 2L);
            emit(new Event("retry", code, reason, message(failure), false, null));
            cancel(retryTask);
            retryTask = TIMER.schedule(this::connect, delay, TimeUnit.MILLISECONDS);
            return;
        }
        if (failure != null) emit(new Event("error", code, reason, message(failure), false, null));
        emit(new Event("close", code, reason, null, false, null));
        stopAndRelease();
    }

    private static boolean retryable(int code, Throwable failure) {
        if (failure instanceof javax.net.ssl.SSLException) return false;
        if (code == 401 || code == 403 || code == 404 || code == 400 || code == 426) return false;
        return failure != null || code == 0 || code == 408 || code == 425 || code == 429 || code >= 500;
    }

    private static String message(Throwable failure) {
        if (failure == null) return null;
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    private void emit(Event event) {
        try { callback.accept(this, event); }
        catch (Throwable callbackFailure) { cancel(); }
    }

    public boolean send(String text) {
        WebSocket current = socket;
        return !stopped.get() && opened && current != null && current.send(text == null ? "" : text);
    }

    public boolean send(byte[] bytes) {
        WebSocket current = socket;
        return !stopped.get() && opened && current != null && current.send(ByteString.of(bytes == null ? new byte[0] : bytes));
    }

    public void close() {
        if (!stopped.compareAndSet(false, true)) return;
        clearTimers();
        WebSocket current = socket;
        if (current != null) current.close(1000, "closed");
        releaseOwner();
    }

    public void cancel() {
        if (!stopped.compareAndSet(false, true)) return;
        clearTimers();
        WebSocket current = socket;
        if (current != null) current.cancel();
        releaseOwner();
    }

    @Override public void close() { close(); }

    private void stopAndRelease() {
        if (!stopped.compareAndSet(false, true)) return;
        clearTimers();
        releaseOwner();
    }

    private void releaseOwner() {
        try { onClosed.run(); } catch (Throwable ignored) {}
    }

    private void clearTimers() {
        cancel(retryTask); cancel(idleTask); cancel(stableTask);
        retryTask = null; idleTask = null; stableTask = null;
    }

    private static void cancel(ScheduledFuture<?> future) {
        if (future != null) future.cancel(false);
    }
}
