package com.github.catvod.net;

import com.github.catvod.Runtime;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InterruptedIOException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Clean-room subset of the published CatVod Net contract. It provides ordinary
 * HTTP requests and owned streaming responses without bundling upstream SDK code.
 */
public final class Net implements AutoCloseable {
    public interface Mapper<T, R> {
        R apply(T item, int index) throws Exception;
    }

    public interface Cookies {
        String getCookie(String url);
        boolean setCookie(String url, String cookie);
    }

    private static final ExecutorService STREAM_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "MyTV Spider HTTP");
        thread.setDaemon(true);
        return thread;
    });
    public final Cookies cookies;
    public final String siteKey;
    private final Set<HttpURLConnection> active = ConcurrentHashMap.newKeySet();
    // Connection registration and Net.close() must be atomic: otherwise close can
    // sweep active just before a racing request adds its newly-created socket.
    private final Object connectionLock = new Object();
    private final Set<Net> children = ConcurrentHashMap.newKeySet();
    private final Set<NetSocket> sockets = ConcurrentHashMap.newKeySet();
    private final Set<WebSocket> oneShotSockets = ConcurrentHashMap.newKeySet();
    private final Set<NetMap<?, ?>> maps = ConcurrentHashMap.newKeySet();
    private final Net parent;
    private final NetCache cache;
    private volatile boolean closed;

    public Net() { this(null, null, null, false); }
    public Net(Cookies cookies) { this(cookies, null, null, false); }
    public Net(Cookies cookies, String siteKey) { this(cookies, siteKey, null, true); }

    private Net(Cookies cookies, String siteKey, Net parent, boolean persistentCache) {
        this.cookies = cookies;
        this.siteKey = siteKey;
        this.parent = parent;
        this.cache = createCache(siteKey, persistentCache);
    }

    private static NetCache createCache(String siteKey, boolean persistent) {
        if (!persistent || siteKey == null || siteKey.trim().isEmpty()) return new NetCache();
        try {
            return new NetCache(new NetStore(siteKey));
        } catch (IllegalStateException contextNotReady) {
            // Host-injection tests and pre-Activity setup may construct Net before
            // Runtime.setContext; keep in-memory behavior until a site owner exists.
            return new NetCache();
        }
    }

    public String getCookie(String url) {
        ensureOpen();
        String value = cookies == null ? null : cookies.getCookie(url);
        return value == null ? "" : value;
    }

    public boolean setCookie(String url, String cookie) {
        ensureOpen();
        return cookies != null && cookies.setCookie(url, cookie);
    }

    /** Cached JSON response with CatVod stale-while-revalidate semantics. */
    public String cached(String key, String optionsJson, java.util.concurrent.Callable<String> loader)
            throws Exception {
        if (loader == null) throw new IllegalArgumentException("Cache loader is required");
        try {
            return cache.cached(key, CacheOptions.from(optionsJson), () -> loadCached(loader)).get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException("Thread interrupted");
            failure.initCause(interrupted);
            throw failure;
        } catch (java.util.concurrent.ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException(cause);
        }
    }

    public CompletableFuture<String> cachedAsync(String key, String optionsJson,
            java.util.function.Supplier<CompletableFuture<String>> loader) {
        ensureOpen();
        return cache.cached(key, CacheOptions.from(optionsJson), loader);
    }

    public String peek(String key) {
        ensureOpen();
        return cache.peek(key);
    }

    public void refresh(String key, String optionsJson, java.util.concurrent.Callable<String> loader) {
        if (loader == null) throw new IllegalArgumentException("Cache loader is required");
        ensureOpen();
        CacheOptions options = CacheOptions.from(optionsJson);
        cache.cached(key, new CacheOptions(options.ttl, false, options.persist),
                () -> loadCached(loader)).whenComplete((value, error) -> { });
    }

    public void clearCache(String key) {
        ensureOpen();
        cache.clear(key);
    }

    public boolean invalidateCache(String key, String expected) {
        ensureOpen();
        return cache.invalidate(key, expected);
    }

    public void clearCache() {
        clearCache(null);
    }

    private CompletableFuture<String> loadCached(java.util.concurrent.Callable<String> loader) {
        CompletableFuture<String> result = new CompletableFuture<>();
        java.util.concurrent.FutureTask<Void> task = new java.util.concurrent.FutureTask<>(() -> {
            try { result.complete(loader.call()); }
            catch (Throwable failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                result.completeExceptionally(failure);
            }
            return null;
        });
        result.whenComplete((value, error) -> { if (result.isCancelled()) task.cancel(true); });
        STREAM_EXECUTOR.execute(task);
        return result;
    }

    public String getUserAgent() { return "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36 MyTV"; }

    public String get(String url) throws Exception { return requestText(url, NetOptions.defaults()); }

    public String get(String url, Map<String, String> headers) throws Exception {
        return requestText(url, options("GET", null, headers, 15000));
    }

    public String get(String url, int timeoutMs) throws Exception {
        return requestText(url, options("GET", null, null, timeoutMs));
    }

    public String post(String url, String body) throws Exception {
        return post(url, body, null);
    }

    public String post(String url, String body, Map<String, String> headers) throws Exception {
        return requestText(url, options("POST", body == null ? "" : body, headers, 15000));
    }

    public String jsonText(String url, String optionsJson) throws Exception {
        NetOptions options = NetOptions.from(optionsJson);
        if (options.getBuffer() != 0)
            throw new IllegalArgumentException("JSON requests require text content");
        JSONObject response = new JSONObject(req(url, optionsJson));
        int code = response.optInt("code", 0);
        String content = response.optString("content", "");
        if (code < 200 || code >= 300)
            throw new IllegalStateException("HTTP " + code + ": " + content);
        return content;
    }

    public String json(String url, String optionsJson) throws Exception {
        String content = jsonText(url, optionsJson);
        Object parsed = new org.json.JSONTokener(content).nextValue();
        if (!(parsed instanceof JSONObject) && !(parsed instanceof JSONArray))
            throw new IllegalArgumentException("HTTP response is not a JSON object or array");
        return content;
    }

    private static NetOptions options(String method, String body,
                                      Map<String, String> headers, int timeoutMs) throws Exception {
        JSONObject value = new JSONObject();
        value.put("method", method);
        value.put("timeout", Math.max(0, timeoutMs));
        value.put("callTimeout", Math.max(0, timeoutMs));
        if (body != null) value.put("body", body);
        if (headers != null) value.put("headers", new JSONObject(headers));
        return NetOptions.from(value.toString());
    }

    /** CatVod-compatible structured request result. */
    public Result request(String url, NetOptions options) {
        NetOptions actual = options == null ? NetOptions.defaults() : options;
        try {
            HttpURLConnection connection = open(url, actual);
            try {
                int code = connection.getResponseCode();
                byte[] body;
                try (InputStream input = responseStream(connection, code);
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
                    body = output.toByteArray();
                }
                return Result.success(code, responseHeaders(connection), body);
            } finally {
                release(connection);
            }
        } catch (Exception failure) {
            return Result.failure(failure);
        }
    }

    /** FongMi CatVod concurrent map: bounded workers, stable result ordering, cancellation on close. */
    public <T, R> java.util.List<R> map(java.util.List<T> items, Mapper<T, R> mapper) throws Exception {
        return map(items, mapper, 4);
    }

    public <T, R> java.util.List<R> map(java.util.List<T> items, Mapper<T, R> mapper, int limit)
            throws Exception {
        if (items == null || mapper == null || limit < 1)
            throw new IllegalArgumentException("Invalid map options");
        if (items.isEmpty()) { ensureOpen(); return new java.util.ArrayList<>(); }
        NetMap<T, R> mapping = createMap(items, mapper, limit);
        try {
            return mapping.start().get();
        } catch (InterruptedException interrupted) {
            mapping.cancel();
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException("Spider map interrupted");
            failure.initCause(interrupted);
            throw failure;
        } catch (java.util.concurrent.ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException(cause);
        }
    }

    private <T, R> NetMap<T, R> createMap(java.util.List<T> items, Mapper<T, R> mapper, int limit) {
        ensureOpen();
        NetMap<T, R> mapping = new NetMap<>(items, mapper, limit, maps::remove);
        maps.add(mapping);
        if (closed) { mapping.cancel(); maps.remove(mapping); }
        return mapping;
    }

    public Result[] batch(String requests) throws IOException { return batch(requests, 4); }

    public Result[] batch(String requests, int limit) throws IOException {
        JsonArray items;
        try { items = JsonParser.parseString(requests).getAsJsonArray(); }
        catch (RuntimeException invalid) { throw new IOException("Invalid Spider batch request JSON", invalid); }
        validateBatch(items, limit);
        if (items.size() == 0) { ensureOpen(); return new Result[0]; }
        NetMap<JsonElement, Result> mapping = createMap(items.asList(),
                (value, index) -> batchRequest(value.getAsJsonObject()), limit);
        try {
            java.util.List<Result> results = mapping.start().get();
            return results.toArray(new Result[0]);
        } catch (InterruptedException interrupted) {
            mapping.cancel();
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException("Spider batch interrupted");
            failure.initCause(interrupted);
            throw failure;
        } catch (java.util.concurrent.ExecutionException failure) {
            throw new IOException("Spider batch failed", failure.getCause());
        } finally {
            mapping.cancel();
        }
    }

    private Result batchRequest(JsonObject item) {
        String url = item.get("url").getAsString();
        JsonElement options = item.get("options");
        return request(url, NetOptions.from(options == null || options.isJsonNull() ? null : options.toString()));
    }

    private static void validateBatch(JsonArray requests, int limit) {
        if (limit < 1) throw new IllegalArgumentException("Batch limit must be positive");
        for (JsonElement value : requests) {
            if (!value.isJsonObject()) throw new IllegalArgumentException("Invalid batch request");
            JsonObject item = value.getAsJsonObject();
            JsonElement url = item.get("url"), options = item.get("options");
            if (url == null || !url.isJsonPrimitive() || !url.getAsJsonPrimitive().isString()
                    || options != null && !options.isJsonNull() && !options.isJsonObject())
                throw new IllegalArgumentException("Invalid batch request");
        }
    }

    public Object[][] batchParts(String requests, int limit) throws IOException {
        JsonArray items;
        try { items = JsonParser.parseString(requests).getAsJsonArray(); }
        catch (RuntimeException invalid) { throw new IOException("Invalid Spider batch request JSON", invalid); }
        Result[] results = batch(requests, limit);
        Object[][] parts = new Object[results.length][];
        for (int i = 0; i < parts.length; i++) {
            JsonElement options = items.get(i).getAsJsonObject().get("options");
            parts[i] = results[i].parts(NetOptions.from(
                    options == null || options.isJsonNull() ? null : options.toString()));
        }
        return parts;
    }

    public Object[] reqParts(String url, String optionsJson) {
        NetOptions actual = NetOptions.from(optionsJson);
        return request(url, actual).parts(actual);
    }

    /** Async request preserving the streaming client's cancellation and response headers. */
    public CompletableFuture<Result> requestAsync(String url, NetOptions options) {
        ensureOpen();
        NetOptions actual = options == null ? NetOptions.defaults() : options;
        CompletableFuture<StreamResult> streamFuture = requestStreamAsync(url, actual);
        CompletableFuture<Result> result = new CompletableFuture<>();
        result.whenComplete((value, error) -> {
            if (result.isCancelled()) streamFuture.cancel(true);
        });
        streamFuture.whenComplete((stream, error) -> {
            if (error != null) {
                result.complete(Result.failure(error));
                return;
            }
            if (stream == null) {
                result.complete(Result.failure(new IOException("Empty Spider HTTP stream")));
                return;
            }
            try (StreamResult input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (result.isCancelled()) throw new InterruptedIOException("Spider request cancelled");
                    output.write(buffer, 0, count);
                }
                result.complete(Result.success(input.code, input.headers, output.toByteArray()));
            } catch (Exception failure) {
                result.complete(Result.failure(failure));
            }
        });
        return result;
    }

    public void enqueue(String url, NetOptions options,
                        java.util.function.Consumer<Result> complete) {
        if (complete == null) throw new IllegalArgumentException("Request completion callback is required");
        requestAsync(url, options).whenComplete((value, error) ->
                complete.accept(error == null ? value : Result.failure(error)));
    }

    /** One-shot CatVod WebSocket exchange: return the first complete message and close. */
    public Object[] wsParts(String url, String optionsJson) {
        NetOptions actual = NetOptions.defaults();
        try {
            actual = NetOptions.from(optionsJson);
            return webSocketOnce(url, actual).parts(actual);
        } catch (Exception failure) {
            return Result.failure(failure).parts(actual);
        }
    }

    public String ws(String url, String optionsJson) {
        NetOptions actual = NetOptions.defaults();
        try {
            actual = NetOptions.from(optionsJson);
            return webSocketOnce(url, actual).json(actual);
        } catch (Exception failure) {
            return Result.failure(failure).json(actual);
        }
    }

    /** Asynchronous one-shot WebSocket request; cancellation interrupts and closes its socket. */
    public CompletableFuture<Result> socketAsync(String url, NetOptions options) {
        ensureOpen();
        NetOptions actual = options == null ? NetOptions.defaults() : options;
        CompletableFuture<Result> result = new CompletableFuture<>();
        java.util.concurrent.FutureTask<Void> task = new java.util.concurrent.FutureTask<>(() -> {
            result.complete(webSocketOnce(url, actual));
            return null;
        });
        result.whenComplete((value, error) -> {
            if (result.isCancelled()) task.cancel(true);
        });
        STREAM_EXECUTOR.execute(task);
        return result;
    }

    public void webSocket(String url, NetOptions options,
                          java.util.function.Consumer<Result> complete) {
        if (complete == null) throw new IllegalArgumentException("WebSocket completion callback is required");
        socketAsync(url, options).whenComplete((value, error) ->
                complete.accept(error == null ? value : Result.failure(error)));
    }

    /** Persistent CatVod WebSocket connection. The callback may run on a background thread. */
    public NetSocket connect(String url, String optionsJson,
                             NetSocket.Listener callback) throws IOException {
        ensureOpen();
        if (callback == null) throw new IllegalArgumentException("WebSocket callback is required");
        NetOptions options = NetOptions.from(optionsJson);
        if (options.getTimeout() <= 0) throw new IllegalArgumentException("WebSocket requires a connect timeout");
        Map<String, String> headers = webSocketHeaders(url, options);
        OkHttpClient client = webSocketClient(options);
        NetSocket[] holder = new NetSocket[1];
        NetSocket socket = new NetSocket(client, webSocketUrl(url, options), () -> webSocketHeaders(url, options), webSocketInitialData(options),
                options.getTimeout(), options.getIdle(), options.isReconnect(), callback,
                response -> {
                    if (usesCookies(options) && cookies != null) {
                        for (String cookie : response.headers().values("Set-Cookie"))
                            cookies.setCookie(url, cookie);
                    }
                },
                () -> {
                    NetSocket value = holder[0];
                    if (value != null) sockets.remove(value);
                    client.dispatcher().executorService().shutdown();
                    client.connectionPool().evictAll();
                });
        holder[0] = socket;
        sockets.add(socket);
        if (closed) socket.cancel();
        else socket.start();
        return socket;
    }

    private Result webSocketOnce(String address, NetOptions options) {
        ensureOpen();
        if (options.getTimeout() <= 0)
            return Result.failure(new IllegalArgumentException("WebSocket requires a timeout"));
        final CountDownLatch completed = new CountDownLatch(1);
        final CountDownLatch socketClosed = new CountDownLatch(1);
        final AtomicReference<Response> handshake = new AtomicReference<>();
        final AtomicReference<byte[]> payload = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<WebSocket> socketRef = new AtomicReference<>();
        OkHttpClient client = webSocketClient(options);
        Request request;
        try {
            Request.Builder requestBuilder = new Request.Builder().url(webSocketUrl(address, options));
            for (Map.Entry<String, String> header : webSocketHeaders(address, options).entrySet()) {
                if (header.getKey() != null && header.getValue() != null)
                    requestBuilder.header(header.getKey(), header.getValue());
            }
            request = requestBuilder.build();
        } catch (Exception invalid) {
            return Result.failure(invalid);
        }
        WebSocket socket = client.newWebSocket(request, new WebSocketListener() {
            @Override public void onOpen(WebSocket webSocket, Response response) {
                handshake.set(response);
                String first = webSocketInitialData(options);
                if (first != null && !first.isEmpty() && !webSocket.send(first)) {
                    failure.set(new IOException("WebSocket initial message was not accepted"));
                    completed.countDown();
                }
            }
            @Override public void onMessage(WebSocket webSocket, String text) {
                payload.compareAndSet(null, text.getBytes(StandardCharsets.UTF_8));
                completed.countDown();
            }
            @Override public void onMessage(WebSocket webSocket, ByteString bytes) {
                payload.compareAndSet(null, bytes.toByteArray());
                completed.countDown();
            }
            @Override public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                socketClosed.countDown();
                if (response != null) handshake.set(response);
                failure.set(error);
                completed.countDown();
            }
            @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                socketClosed.countDown();
                if (payload.get() == null && failure.get() == null)
                    failure.set(new IOException("WebSocket closed before receiving a message"));
                completed.countDown();
            }
        });
        socketRef.set(socket);
        oneShotSockets.add(socket);
        if (closed) socket.cancel();
        try {
            boolean received = options.getTimeout() <= 0
                    ? awaitUnbounded(completed)
                    : completed.await(options.getTimeout(), TimeUnit.MILLISECONDS);
            if (!received) {
                socket.cancel();
                return Result.failure(new java.net.SocketTimeoutException("WebSocket first-message timeout"));
            }
            Response response = handshake.get();
            if (response != null && response.code() != 101) {
                if (usesCookies(options) && cookies != null) {
                    for (String cookie : response.headers().values("Set-Cookie"))
                        cookies.setCookie(address, cookie);
                }
                try { return Result.handshakeFailure(response); }
                finally { response.close(); }
            }
            Throwable error = failure.get();
            if (error != null) return Result.failure(error);
            if (response == null || response.code() != 101)
                return Result.failure(new IOException("WebSocket upgrade failed"));
            byte[] body = payload.get();
            if (body == null) body = new byte[0];
            Map<String, String> responseHeaders = new LinkedHashMap<>();
            for (String name : response.headers().names()) {
                responseHeaders.put(name, String.join(", ", response.headers().values(name)));
            }
            if (usesCookies(options) && cookies != null) {
                for (String cookie : response.headers().values("Set-Cookie")) cookies.setCookie(address, cookie);
            }
            return Result.success(101, responseHeaders, body);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            socket.cancel();
            return Result.failure(interrupted);
        } finally {
            WebSocket current = socketRef.get();
            if (current != null) {
                current.close(1000, "one-shot complete");
                try {
                    if (!socketClosed.await(750, TimeUnit.MILLISECONDS)) current.cancel();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    current.cancel();
                }
                oneShotSockets.remove(current);
            }
            client.dispatcher().executorService().shutdown();
            client.connectionPool().evictAll();
        }
    }

    private static boolean awaitUnbounded(CountDownLatch latch) throws InterruptedException {
        latch.await();
        return true;
    }

    private OkHttpClient webSocketClient(NetOptions options) {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectTimeout(options.getTimeout(), TimeUnit.MILLISECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(options.getTimeout(), TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false);
        if (options.getPing() > 0) builder.pingInterval(options.getPing(), TimeUnit.MILLISECONDS);
        return builder.build();
    }

    private Map<String, String> webSocketHeaders(String address, NetOptions options) {
        Map<String, String> result = new LinkedHashMap<>(options.getHeader());
        if (usesCookies(options) && cookies != null) {
            String cookie = getCookie(address);
            if (!cookie.isEmpty()) result.put("Cookie", cookie);
        }
        return result;
    }

    private static String normalizeWebSocketUrl(String address) {
        if (address == null) throw new IllegalArgumentException("WebSocket URL is required");
        if (address.startsWith("https://")) return "wss://" + address.substring(8);
        if (address.startsWith("http://")) return "ws://" + address.substring(7);
        if (address.startsWith("ws://") || address.startsWith("wss://")) return address;
        throw new IllegalArgumentException("WebSocket URL must use ws, wss, http or https");
    }

    private static String webSocketUrl(String address, NetOptions options) {
        String normalized = normalizeWebSocketUrl(address);
        boolean secure = normalized.startsWith("wss://");
        String httpAddress = secure ? "https://" + normalized.substring(6)
                : "http://" + normalized.substring(5);
        HttpUrl parsed = HttpUrl.get(httpAddress);
        HttpUrl.Builder builder = parsed.newBuilder();
        com.google.gson.JsonElement params = options.getParams();
        if (params != null && !params.isJsonNull()) {
            if (!params.isJsonObject()) throw new IllegalArgumentException("params must be an object");
            for (Map.Entry<String, com.google.gson.JsonElement> entry : params.getAsJsonObject().entrySet()) {
                com.google.gson.JsonElement value = entry.getValue();
                if (value == null || value.isJsonNull()) continue;
                if (value.isJsonArray()) {
                    for (com.google.gson.JsonElement item : value.getAsJsonArray())
                        addWebSocketQueryParameter(builder, entry.getKey(), item);
                } else {
                    addWebSocketQueryParameter(builder, entry.getKey(), value);
                }
            }
        }
        String result = builder.build().toString();
        return secure ? "wss://" + result.substring(8) : "ws://" + result.substring(7);
    }

    private static void addWebSocketQueryParameter(HttpUrl.Builder builder, String key,
                                                    com.google.gson.JsonElement value) {
        if (value == null || value.isJsonNull()) return;
        if (!value.isJsonPrimitive()) throw new IllegalArgumentException("Query values must be scalar");
        builder.addQueryParameter(key, value.getAsString());
    }

    private static String webSocketInitialData(NetOptions options) {
        com.google.gson.JsonElement value = options.getData();
        if (value != null) return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : value.toString();
        return options.getBody();
    }

    public String req(String url, String optionsJson) throws Exception {
        NetOptions options = NetOptions.from(optionsJson);
        HttpURLConnection connection = open(url, options);
        try {
            int code = connection.getResponseCode();
            Map<String, String> responseHeaders = responseHeaders(connection);
            String content = readText(responseStream(connection, code));
            JSONObject result = new JSONObject();
            result.put("code", code);
            result.put("headers", new JSONObject(responseHeaders));
            result.put("content", content);
            result.put("error", code >= 400 ? content : JSONObject.NULL);
            return result.toString();
        } finally {
            release(connection);
        }
    }

    /**
     * CatVod-compatible file download entrypoint. Writes to a private temporary
     * file and only replaces the destination after a complete successful response.
     * The active connection is owned by this Net instance, so close() and future
     * cancellation both interrupt the transfer.
     */
    public void download(String url, String optionsJson, File file) throws IOException {
        CompletableFuture<String> pending = downloadAsync(url, optionsJson, file);
        try {
            pending.get();
        } catch (InterruptedException error) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException("Spider download interrupted");
            failure.initCause(error);
            throw failure;
        } catch (java.util.concurrent.ExecutionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            throw new IOException("Spider download failed", cause);
        }
    }

    public CompletableFuture<String> downloadAsync(String url, String optionsJson, File file) {
        if (file == null) throw new IllegalArgumentException("Download destination is required");
        final NetOptions options;
        final File target;
        try {
            ensureOpen();
            options = NetOptions.from(optionsJson);
            target = file.isAbsolute() ? file : new File(Runtime.context().getCacheDir(), file.getPath());
            if (target.isDirectory()) throw new IOException("Download destination is a directory");
            File parentDirectory = target.getAbsoluteFile().getParentFile();
            if (parentDirectory == null || (!parentDirectory.isDirectory() && !parentDirectory.mkdirs()))
                throw new IOException("Unable to create download directory");
        } catch (Exception error) {
            CompletableFuture<String> failed = new CompletableFuture<>();
            failed.completeExceptionally(error);
            return failed;
        }

        AtomicReference<HttpURLConnection> connectionRef = new AtomicReference<>();
        CompletableFuture<String> future = new CompletableFuture<>();
        future.whenComplete((result, error) -> {
            if (future.isCancelled()) {
                HttpURLConnection connection = connectionRef.get();
                if (connection != null) connection.disconnect();
            }
        });
        STREAM_EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            File temporary = null;
            try {
                ensureOpen();
                connection = open(url, options);
                connectionRef.set(connection);
                if (future.isCancelled() || closed) {
                    connection.disconnect();
                    throw new InterruptedIOException("Spider download cancelled");
                }
                int status = connection.getResponseCode();
                updateCookies(connection, url, options);
                if (status < 200 || status >= 300) {
                    String detail = readText(responseStream(connection, status));
                    throw new IOException("Spider download HTTP " + status
                            + (detail.isEmpty() ? "" : ": " + detail));
                }
                long expected = options.getSize();
                long contentLength = -1L;
                try {
                    String rawLength = connection.getHeaderField("Content-Length");
                    if (rawLength != null) contentLength = Long.parseLong(rawLength.trim());
                } catch (NumberFormatException ignored) { }
                if (expected > 0 && contentLength >= 0 && contentLength != expected)
                    throw new IOException("Spider download size mismatch: expected "
                            + expected + " bytes, received " + contentLength);
                long limit = options.getMaxBytes();
                if (contentLength > limit)
                    throw new IOException("Spider download exceeds maxBytes limit");
                String prefix = target.getName();
                while (prefix.length() < 3) prefix += "_";
                temporary = File.createTempFile(prefix, ".part", target.getAbsoluteFile().getParentFile());
                long total = 0L;
                try (InputStream input = new java.io.BufferedInputStream(responseStream(connection, status));
                     FileOutputStream output = new FileOutputStream(temporary, false)) {
                    byte[] buffer = new byte[32768];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (future.isCancelled() || closed || Thread.currentThread().isInterrupted())
                            throw new InterruptedIOException("Spider download cancelled");
                        total += count;
                        if (total > limit) throw new IOException("Spider download exceeds maxBytes limit");
                        output.write(buffer, 0, count);
                    }
                    output.getFD().sync();
                }
                if (expected > 0 && total != expected)
                    throw new IOException("Spider download size mismatch: expected "
                            + expected + " bytes, received " + total);
                if (future.isCancelled() || closed)
                    throw new InterruptedIOException("Spider download cancelled before publish");
                File backup = null;
                if (target.exists()) {
                    backup = File.createTempFile(prefix, ".backup", target.getAbsoluteFile().getParentFile());
                    if (!backup.delete() || !target.renameTo(backup))
                        throw new IOException("Unable to preserve previous download");
                }
                if (!temporary.renameTo(target)) {
                    if (backup != null && !backup.renameTo(target))
                        throw new IOException("Unable to publish download or restore previous file");
                    throw new IOException("Unable to publish completed download");
                }
                temporary = null;
                if (backup != null && backup.exists() && !backup.delete())
                    backup.deleteOnExit();
                future.complete(target.getAbsolutePath());
            } catch (Exception error) {
                future.completeExceptionally(error);
            } finally {
                connectionRef.set(null);
                release(connection);
                if (temporary != null && temporary.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    temporary.delete();
                }
            }
        });
        return future;
    }

    public CompletableFuture<StreamResult> requestStreamAsync(String url, NetOptions options) {
        ensureOpen();
        NetOptions actual = options == null ? NetOptions.defaults() : options;
        AtomicReference<HttpURLConnection> connectionRef = new AtomicReference<>();
        CompletableFuture<StreamResult> future = new CompletableFuture<StreamResult>() {
            @Override public boolean cancel(boolean mayInterruptIfRunning) {
                boolean cancelled = super.cancel(mayInterruptIfRunning);
                if (cancelled) {
                    // CompletableFuture cancellation does not reliably interrupt
                    // supplyAsync's blocking HttpURLConnection read. Disconnect the
                    // exact in-flight hop so closing a Spider stream really stops I/O.
                    HttpURLConnection connection = connectionRef.getAndSet(null);
                    if (connection != null) release(connection);
                }
                return cancelled;
            }
        };
        STREAM_EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            try {
                if (future.isCancelled()) return;
                connection = open(url, actual, connectionRef, future);
                int code = connection.getResponseCode();
                InputStream input = responseStream(connection, code);
                StreamResult result = new StreamResult(this, connection, input, code,
                        connection.getContentType(), responseHeaders(connection));
                // Cancellation can race response-header completion. Never leak a
                // response body that could not be delivered to the caller.
                if (!future.complete(result)) result.close();
            } catch (Exception failure) {
                if (connection != null) release(connection);
                if (!future.isCancelled()) future.completeExceptionally(failure);
            } finally {
                connectionRef.set(null);
            }
        });
        return future;
    }

    public Net session() {
        ensureOpen();
        // Match browser/OkHttp cookie semantics: scope cookies by host, path,
        // secure flag and expiry instead of the exact URL string. Each Spider
        // session still owns an independent jar and is closed with its parent.
        Net child = new Net(new SessionCookies(), siteKey, this, false);
        children.add(child);
        return child;
    }

    private static final class SessionCookies implements Cookies {
        private final CookieManager manager =
                new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);

        @Override public synchronized String getCookie(String address) {
            if (address == null || address.trim().isEmpty()) return "";
            try {
                Map<String, java.util.List<String>> headers =
                        manager.get(URI.create(address), Collections.<String, java.util.List<String>>emptyMap());
                StringBuilder result = new StringBuilder();
                for (Map.Entry<String, java.util.List<String>> entry : headers.entrySet()) {
                    if (!"Cookie".equalsIgnoreCase(entry.getKey())
                            && !"Cookie2".equalsIgnoreCase(entry.getKey())) continue;
                    for (String value : entry.getValue()) {
                        if (value == null || value.trim().isEmpty()) continue;
                        if (result.length() > 0) result.append("; ");
                        result.append(value);
                    }
                }
                return result.toString();
            } catch (Exception invalidAddress) {
                return "";
            }
        }

        @Override public synchronized boolean setCookie(String address, String cookie) {
            if (address == null || address.trim().isEmpty()
                    || cookie == null || cookie.trim().isEmpty()) return false;
            try {
                manager.put(URI.create(address),
                        Collections.singletonMap("Set-Cookie", Collections.singletonList(cookie)));
                return true;
            } catch (Exception invalidCookie) {
                return false;
            }
        }
    }

    public void sleep(long milliseconds) throws InterruptedException {
        ensureOpen();
        if (milliseconds < 0) throw new IllegalArgumentException("milliseconds must not be negative");
        Thread.sleep(milliseconds);
        ensureOpen();
    }

    private String requestText(String url, NetOptions options) throws Exception {
        HttpURLConnection connection = open(url, options);
        try {
            int code = connection.getResponseCode();
            return readText(responseStream(connection, code));
        } finally {
            release(connection);
        }
    }

    /** CatVod-compatible query encoding: preserve existing query and repeat array keys. */
    private static HttpUrl buildHttpUrl(String address, NetOptions options) {
        HttpUrl parsed = HttpUrl.parse(address);
        if (parsed == null) throw new IllegalArgumentException("Invalid HTTP URL");
        HttpUrl.Builder builder = parsed.newBuilder();
        com.google.gson.JsonElement params = options.getParams();
        if (params == null || params.isJsonNull()) return builder.build();
        if (!params.isJsonObject()) throw new IllegalArgumentException("params must be an object");
        for (Map.Entry<String, com.google.gson.JsonElement> entry : params.getAsJsonObject().entrySet()) {
            com.google.gson.JsonElement value = entry.getValue();
            if (value == null || value.isJsonNull()) continue;
            if (value.isJsonArray()) {
                for (com.google.gson.JsonElement item : value.getAsJsonArray())
                    addHttpQueryParameter(builder, entry.getKey(), item);
            } else {
                addHttpQueryParameter(builder, entry.getKey(), value);
            }
        }
        return builder.build();
    }

    private static void addHttpQueryParameter(HttpUrl.Builder builder, String key,
                                               com.google.gson.JsonElement value) {
        if (value == null || value.isJsonNull()) return;
        if (!value.isJsonPrimitive()) throw new IllegalArgumentException("Query values must be scalar");
        builder.addQueryParameter(key, value.getAsString());
    }

    private HttpURLConnection open(String address, NetOptions options) throws Exception {
        return open(address, options, null, null);
    }

    private HttpURLConnection open(String address, NetOptions options,
                                   AtomicReference<HttpURLConnection> connectionRef,
                                   CompletableFuture<?> cancellation) throws Exception {
        ensureOpen();
        if (address == null || !(address.startsWith("http://") || address.startsWith("https://")))
            throw new IllegalArgumentException("Spider HTTP URL must use http or https");

        String currentUrl = buildHttpUrl(address, options).toString();
        String method = options.method;
        String requestBody = options.message();
        Map<String, String> headers = new LinkedHashMap<>(options.getHeader());

        // Handle redirects one hop at a time so each response's Set-Cookie is
        // applied to the URL that issued it before the next request is opened.
        for (int redirects = 0; ; redirects++) {
            ensureOpen();
            if (cancellation != null && cancellation.isCancelled())
                throw new java.util.concurrent.CancellationException("Spider stream request cancelled");
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(currentUrl).openConnection();
                registerActiveConnection(connection);
                if (connectionRef != null) {
                    connectionRef.set(connection);
                    if (cancellation.isCancelled()) {
                        release(connection);
                        connection = null;
                        throw new java.util.concurrent.CancellationException("Spider stream request cancelled");
                    }
                }
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(options.timeoutMs);
                connection.setReadTimeout(options.callTimeoutMs);
                connection.setRequestMethod(method);
                connection.setRequestProperty("User-Agent", getUserAgent());
                for (Map.Entry<String, String> header : headers.entrySet()) {
                    if (header.getKey() != null && header.getValue() != null)
                        connection.setRequestProperty(header.getKey(), header.getValue());
                }
                if (usesCookies(options)) {
                    String cookie = getCookie(currentUrl);
                    if (!cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
                }

                if (requestBody != null && allowsBody(method)) {
                    if (headers.keySet().stream().noneMatch(key -> "Content-Type".equalsIgnoreCase(key))) {
                        String contentType = "form".equalsIgnoreCase(options.getPostType())
                                ? "application/x-www-form-urlencoded; charset=utf-8"
                                : "text".equalsIgnoreCase(options.getPostType())
                                ? "text/plain; charset=utf-8" : "application/json; charset=utf-8";
                        connection.setRequestProperty("Content-Type", contentType);
                    }
                    connection.setDoOutput(true);
                    byte[] bytes = requestBody.getBytes(StandardCharsets.UTF_8);
                    connection.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(bytes);
                    }
                }

                int code = connection.getResponseCode();
                updateCookies(connection, currentUrl, options);
                String location = connection.getHeaderField("Location");
                if (!options.isRedirect() || !isRedirectResponse(code)
                        || location == null || location.trim().isEmpty()) {
                    return connection;
                }
                if (redirects >= 19)
                    throw new java.net.ProtocolException("Too many HTTP redirects");

                String nextUrl = new URL(new URL(currentUrl), location).toString();
                if (!(nextUrl.startsWith("http://") || nextUrl.startsWith("https://")))
                    throw new java.net.ProtocolException("Redirect target must use HTTP or HTTPS");

                if (!sameOrigin(currentUrl, nextUrl)) {
                    removeHeader(headers, "Authorization");
                    removeHeader(headers, "Proxy-Authorization");
                    removeHeader(headers, "Cookie");
                    removeHeader(headers, "Host");
                }
                if (code == HttpURLConnection.HTTP_SEE_OTHER
                        || ((code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP) && "POST".equals(method))) {
                    if (!"HEAD".equals(method)) method = "GET";
                    requestBody = null;
                    removeHeader(headers, "Content-Type");
                    removeHeader(headers, "Content-Length");
                    removeHeader(headers, "Transfer-Encoding");
                }

                release(connection);
                if (connectionRef != null) connectionRef.compareAndSet(connection, null);
                connection = null;
                currentUrl = nextUrl;
            } catch (Exception failure) {
                if (connection != null) release(connection);
                throw failure;
            }
        }
    }

    private static boolean isRedirectResponse(int code) {
        return code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == 307 || code == 308;
    }

    private static boolean sameOrigin(String first, String second) throws Exception {
        URL a = new URL(first);
        URL b = new URL(second);
        return a.getProtocol().equalsIgnoreCase(b.getProtocol())
                && a.getHost().equalsIgnoreCase(b.getHost())
                && effectivePort(a) == effectivePort(b);
    }

    private static int effectivePort(URL url) {
        if (url.getPort() >= 0) return url.getPort();
        return "https".equalsIgnoreCase(url.getProtocol()) ? 443 : 80;
    }

    private static void removeHeader(Map<String, String> headers, String name) {
        java.util.Iterator<String> iterator = headers.keySet().iterator();
        while (iterator.hasNext()) {
            if (name.equalsIgnoreCase(iterator.next())) iterator.remove();
        }
    }

    private static boolean allowsBody(String method) {
        return "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method);
    }

    private static InputStream responseStream(HttpURLConnection connection, int code) throws IOException {
        InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
        return stream == null ? new java.io.ByteArrayInputStream(new byte[0]) : stream;
    }

    private static String readText(InputStream input) throws IOException {
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) >= 0) output.write(buffer, 0, count);
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private boolean usesCookies(NetOptions options) { return parent != null || options.isCookie(); }

    private void updateCookies(HttpURLConnection connection, String url, NetOptions options) {
        if (!usesCookies(options) || cookies == null) return;
        for (Map.Entry<String, java.util.List<String>> entry : connection.getHeaderFields().entrySet()) {
            if (entry.getKey() == null || !"Set-Cookie".equalsIgnoreCase(entry.getKey())
                    || entry.getValue() == null) continue;
            for (String cookie : entry.getValue()) {
                if (cookie != null && !cookie.isEmpty()) cookies.setCookie(url, cookie);
            }
        }
    }

    private static Map<String, String> responseHeaders(HttpURLConnection connection) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, java.util.List<String>> entry : connection.getHeaderFields().entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) continue;
            result.put(entry.getKey(), String.join(", ", entry.getValue()));
            if ("Set-Cookie".equalsIgnoreCase(entry.getKey()) && entry.getValue().size() > 0) {
                for (String cookie : entry.getValue()) {
                    // Cookie updates are opt-in and applied by callers using setCookie.
                }
            }
        }
        return Collections.unmodifiableMap(result);
    }

    void registerActiveConnection(HttpURLConnection connection) throws IOException {
        if (connection == null) throw new IllegalArgumentException("connection is required");
        synchronized (connectionLock) {
            if (closed) {
                connection.disconnect();
                throw new IOException("Spider Net is closed");
            }
            active.add(connection);
        }
    }

    private void release(HttpURLConnection connection) {
        if (connection == null) return;
        active.remove(connection);
        connection.disconnect();
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider Net is closed");
    }

    @Override public void close() {
        Set<HttpURLConnection> connections;
        synchronized (connectionLock) {
            if (closed) return;
            closed = true;
            connections = new java.util.HashSet<>(active);
            active.clear();
        }
        cache.close();
        for (NetMap<?, ?> mapping : maps) mapping.cancel();
        maps.clear();
        for (Net child : children) child.close();
        children.clear();
        for (NetSocket socket : sockets) socket.cancel();
        sockets.clear();
        for (WebSocket socket : oneShotSockets) socket.cancel();
        oneShotSockets.clear();
        for (HttpURLConnection connection : connections) {
            if (connection != null) connection.disconnect();
        }
        if (parent != null) parent.children.remove(this);
    }

    public static final class Result {
        public final Object code;
        public final Map<String, Object> headers;
        public final byte[] body;
        public final String error;

        private Result(Object code, Map<String, Object> headers, byte[] body, String error) {
            this.code = code;
            this.headers = headers;
            this.body = body;
            this.error = error;
        }

        static Result success(int code, Map<String, String> sourceHeaders, byte[] body) {
            Map<String, Object> values = new LinkedHashMap<>();
            values.putAll(sourceHeaders);
            return new Result(code, Collections.unmodifiableMap(values), body, null);
        }

        static Result handshakeFailure(Response response) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (String name : response.headers().names()) {
                values.put(name, String.join(", ", response.headers().values(name)));
            }
            return new Result(response.code(), Collections.unmodifiableMap(values), new byte[0],
                    "WebSocket handshake failed (HTTP " + response.code() + ")");
        }

        public static Result failure(Throwable failure) {
            String message = failure == null ? "Network request failed"
                    : failure.getClass().getSimpleName() + ": "
                    + (failure.getMessage() == null ? "Network request failed" : failure.getMessage());
            return new Result("", Collections.<String, Object>emptyMap(), new byte[0], message);
        }

        private Map<String, Object> metadata() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("code", code);
            value.put("headers", headers);
            if (error != null) value.put("error", error);
            return value;
        }

        private Object content(NetOptions options) {
            if (error != null) return "";
            switch (options.getBuffer()) {
                case 1:
                case 3: return body;
                case 2: return android.util.Base64.encodeToString(body, android.util.Base64.NO_WRAP);
                default:
                    try { return new String(body, options.getCharset()); }
                    catch (Exception invalidCharset) { return new String(body, StandardCharsets.UTF_8); }
            }
        }

        public Object[] parts(NetOptions options) {
            return new Object[]{new JSONObject(metadata()).toString(), content(options)};
        }

        public String json(NetOptions options) {
            JSONObject value = new JSONObject(metadata());
            try {
                Object content = content(options);
                if (content instanceof byte[]) content = android.util.Base64.encodeToString((byte[]) content, android.util.Base64.NO_WRAP);
                value.put("content", content);
                return value.toString();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }

        public String text() {
            try { return new String(body, StandardCharsets.UTF_8.name()); }
            catch (Exception impossible) { return ""; }
        }
    }

    public static final class StreamResult extends FilterInputStream {
        public final int code;
        public final String contentType;
        public final Map<String, String> headers;
        private final Net owner;
        private final HttpURLConnection connection;
        private boolean streamClosed;

        private StreamResult(Net owner, HttpURLConnection connection, InputStream input,
                             int code, String contentType, Map<String, String> headers) {
            super(input);
            this.owner = owner;
            this.connection = connection;
            this.code = code;
            this.contentType = contentType == null ? "application/octet-stream" : contentType;
            this.headers = headers;
        }

        @Override public synchronized void close() throws IOException {
            if (streamClosed) return;
            streamClosed = true;
            try { super.close(); } finally { owner.release(connection); }
        }
    }
}
