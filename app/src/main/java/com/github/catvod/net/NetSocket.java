package com.github.catvod.net;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONObject;
import androidx.annotation.Keep;

import java.io.IOException;
import java.net.ProtocolException;
import java.security.cert.CertificateException;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.function.Consumer;

/** CatVod-compatible persistent WebSocket connection handle. */
@Keep
public final class NetSocket implements AutoCloseable {
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "MyTV Spider WebSocket timer");
        thread.setDaemon(true);
        return thread;
    });

    /** Binary-compatible callback shape used by CatVod Java Spider JARs. */
    @Keep
    @FunctionalInterface
    public interface Listener {
        void accept(NetSocket socket, Event event);
    }

    @FunctionalInterface
    interface HeaderProvider {
        Map<String, String> get();
    }

    @FunctionalInterface
    interface HandshakeListener {
        void onHandshake(Response response);
    }

    @Keep
    public static final class Event {
        public final String type;
        public final Object content;
        public final boolean binary;
        public final int code;
        public final String reason;
        public final String error;

        Event(String type, Object content, int code, String reason, String error) {
            this.type = type;
            this.content = content;
            this.binary = content instanceof byte[];
            this.code = code;
            this.reason = reason;
            this.error = error;
        }

        public Object[] parts() {
            JSONObject metadata = new JSONObject();
            try {
                metadata.put("type", type);
                if ("message".equals(type)) metadata.put("binary", binary);
                if ("open".equals(type) || "close".equals(type) || "retry".equals(type))
                    metadata.put("code", code);
                if (reason != null) metadata.put("reason", reason);
                if (error != null) metadata.put("error", error);
            } catch (Exception impossible) {
                throw new IllegalStateException(impossible);
            }
            return new Object[]{metadata.toString(), content};
        }
    }

    private final OkHttpClient client;
    private final String url;
    private final HeaderProvider headers;
    private final String initialData;
    private final long idleMs;
    private final long connectTimeoutMs;
    private final boolean reconnect;
    private final Listener listener;
    private final HandshakeListener onHandshake;
    private final Runnable onClosed;
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final Object callbackLock = new Object();
    private volatile WebSocket socket;
    private volatile ScheduledFuture<?> retryTask;
    private volatile ScheduledFuture<?> timeoutTask;
    private volatile ScheduledFuture<?> idleTask;
    private volatile ScheduledFuture<?> closeTask;
    private volatile long retryDelayMs = 1000L;
    private volatile long openedAtNanos;
    private volatile boolean opened;
    private volatile boolean closing;
    private volatile int generation;

    NetSocket(OkHttpClient client, String url, HeaderProvider headers,
              String initialData, long connectTimeoutMs, long idleMs, boolean reconnect,
              Listener listener, HandshakeListener onHandshake, Runnable onClosed) {
        this.client = client;
        this.url = normalizeUrl(url);
        this.headers = headers;
        this.initialData = initialData;
        this.connectTimeoutMs = Math.max(0L, connectTimeoutMs);
        this.idleMs = Math.max(0L, idleMs);
        this.reconnect = reconnect;
        this.listener = listener;
        this.onHandshake = onHandshake;
        this.onClosed = onClosed;
    }

    void start() { connect(); }

    private synchronized void connect() {
        if (stopped.get()) return;
        final int token = ++generation;
        opened = false;
        Request.Builder request = new Request.Builder().url(url);
        for (Map.Entry<String, String> header : headers.get().entrySet()) {
            if (header.getKey() != null && header.getValue() != null)
                request.header(header.getKey(), header.getValue());
        }
        if (connectTimeoutMs > 0) {
            timeoutTask = TIMER.schedule(() -> expire(token, "WebSocket connection timeout"),
                    connectTimeoutMs, TimeUnit.MILLISECONDS);
        }
        socket = client.newWebSocket(request.build(), new WebSocketListener() {
            @Override public void onOpen(WebSocket webSocket, Response response) {
                if (!isCurrent(token)) { webSocket.cancel(); return; }
                socket = webSocket;
                opened = true;
                openedAtNanos = System.nanoTime();
                try { onHandshake.onHandshake(response); } catch (Throwable ignored) {}
                cancel(timeoutTask);
                if (initialData != null && !initialData.isEmpty() && !webSocket.send(initialData)) {
                    finishOrRetry(token, 1006, "", "IOException: WebSocket send failed", false);
                    return;
                }
                emit(new Event("open", null, 101, null, null));
                armIdle(token);
            }

            @Override public void onMessage(WebSocket webSocket, String text) {
                if (!isCurrent(token) || closing) return;
                armIdle(token);
                emit(new Event("message", text, 0, null, null));
            }

            @Override public void onMessage(WebSocket webSocket, ByteString bytes) {
                if (!isCurrent(token) || closing) return;
                armIdle(token);
                emit(new Event("message", bytes.toByteArray(), 0, null, null));
            }

            @Override public void onClosing(WebSocket webSocket, int code, String reason) {
                if (isCurrent(token)) webSocket.close(code, reason);
            }

            @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                boolean recoverable = code == 1000 || code == 1001 || code == 1011
                        || code == 1012 || code == 1013;
                finishOrRetry(token, code, reason, null, recoverable);
            }

            @Override public void onFailure(WebSocket webSocket, Throwable failure, Response response) {
                int code = response == null ? 0 : response.code();
                String reason = response == null ? null : response.message();
                boolean recoverable = isRecoverable(failure);
                if (response != null) {
                    try { onHandshake.onHandshake(response); } catch (Throwable ignored) {}
                    recoverable = code == 408 || code == 425 || code == 429 || (code >= 500 && code <= 599);
                    response.close();
                }
                finishOrRetry(token, code, reason, message(failure), recoverable);
            }
        });    }

    private static String normalizeUrl(String value) {
        if (value == null) throw new IllegalArgumentException("WebSocket URL is required");
        if (value.startsWith("https://")) return "wss://" + value.substring(8);
        if (value.startsWith("http://")) return "ws://" + value.substring(7);
        if (value.startsWith("ws://") || value.startsWith("wss://")) return value;
        throw new IllegalArgumentException("WebSocket URL must use ws, wss, http or https");
    }

    private boolean isCurrent(int token) {
        return !stopped.get() && generation == token;
    }

    private void armIdle(int token) {
        if (idleMs <= 0 || !isCurrent(token) || closing) return;
        cancel(idleTask);
        idleTask = TIMER.schedule(() -> expire(token, "WebSocket receive timeout"),
                idleMs, TimeUnit.MILLISECONDS);
    }

    private void expire(int token, String reason) {
        if (!isCurrent(token) || closing) return;
        if (opened && "WebSocket connection timeout".equals(reason)) return;
        finishOrRetry(token, 408, reason, reason, true);
    }

    private void finishOrRetry(int token, int code, String reason, String error, boolean recoverable) {
        synchronized (this) {
            if (!isCurrent(token)) return;
            if (reconnect && recoverable && !closing) {
                if (opened && System.nanoTime() - openedAtNanos >= TimeUnit.SECONDS.toNanos(30))
                    retryDelayMs = 1000L;
                long delay = retryDelayMs;
                retryDelayMs = Math.min(30000L, retryDelayMs * 2L);
                generation++;
                opened = false;
                clearConnectionTimers();
                WebSocket previous = socket;
                socket = null;
                if (previous != null) previous.cancel();
                emit(new Event("retry", null, code, reason, error));
                retryTask = TIMER.schedule(this::connect, delay, TimeUnit.MILLISECONDS);
                return;
            }
            if (!stopped.compareAndSet(false, true)) return;
            generation++;
            clearAllTimers();
            cancel(closeTask);
            closeTask = null;
            if (error != null) emit(new Event("error", null, 0, null, error));
            emit(new Event("close", null, code, reason, null));
            WebSocket previous = socket;
            socket = null;
            if (previous != null) previous.cancel();
            releaseOwner();
        }
    }

    private static boolean isRecoverable(Throwable error) {
        if (!(error instanceof IOException) || error instanceof ProtocolException) return false;
        if (error instanceof javax.net.ssl.SSLPeerUnverifiedException) return false;
        if (error instanceof javax.net.ssl.SSLHandshakeException && error.getCause() instanceof CertificateException)
            return false;
        return true;
    }

    private static String message(Throwable failure) {
        if (failure == null) return null;
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    private void emit(Event event) {
        synchronized (callbackLock) {
            if (listener == null) return;
            try { listener.accept(this, event); }
            catch (Throwable callbackFailure) {
                if (!"close".equals(event.type)) cancel();
            }
        }
    }

    public boolean send(String text) {
        if (text == null) throw new IllegalArgumentException("WebSocket text is null");
        WebSocket current = socket;
        return !stopped.get() && current != null && current.send(text);
    }

    public boolean send(byte[] bytes) {
        if (bytes == null) throw new IllegalArgumentException("WebSocket bytes are null");
        WebSocket current = socket;
        return !stopped.get() && current != null && current.send(ByteString.of(bytes));
    }

    /** Gracefully close the WebSocket; the owner remains alive until the close callback. */
    public void close() {
        synchronized (this) {
            if (stopped.get() || closing) return;
            if (!opened) {
                finishOrRetry(generation, 1001, "Canceled", null, false);
                return;
            }
            closing = true;
            clearAllTimers();
            WebSocket current = socket;
            if (current == null || !current.close(1000, "")) {
                if (current != null) current.cancel();
                finishOrRetry(generation, 1001, "Canceled", null, false);
                return;
            }
            closeTask = TIMER.schedule(() -> {
                WebSocket pending = socket;
                if (pending != null) pending.cancel();
                finishOrRetry(generation, 1000, "", null, false);
            }, 1500, TimeUnit.MILLISECONDS);
        }
    }

    /** Immediately abort the socket without waiting for a close handshake. */
    public void cancel() {
        if (!stopped.compareAndSet(false, true)) return;
        generation++;
        clearAllTimers();
        cancel(closeTask);
        closeTask = null;
        WebSocket current = socket;
        socket = null;
        if (current != null) current.cancel();
        emit(new Event("close", null, 1001, "Canceled", null));
        releaseOwner();
    }

    private void releaseOwner() {
        try { onClosed.run(); } catch (Throwable ignored) {}
    }

    private void clearConnectionTimers() {
        cancel(timeoutTask);
        cancel(idleTask);
        timeoutTask = null;
        idleTask = null;
    }

    private void clearAllTimers() {
        clearConnectionTimers();
        cancel(retryTask);
        retryTask = null;
    }

    private static void cancel(ScheduledFuture<?> future) {
        if (future != null) future.cancel(false);
    }
}
