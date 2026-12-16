package com.github.catvod.net;

import com.github.catvod.Runtime;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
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
    private final Set<Net> children = ConcurrentHashMap.newKeySet();
    private final Net parent;
    private volatile boolean closed;

    public Net() { this(null, null, null); }
    public Net(Cookies cookies) { this(cookies, null, null); }
    public Net(Cookies cookies, String siteKey) { this(cookies, siteKey, null); }

    private Net(Cookies cookies, String siteKey, Net parent) {
        this.cookies = cookies;
        this.siteKey = siteKey;
        this.parent = parent;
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
                updateCookies(connection, url, actual);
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

    public Object[] reqParts(String url, String optionsJson) {
        NetOptions actual = NetOptions.from(optionsJson);
        return request(url, actual).parts(actual);
    }

    public Object[] wsParts(String url, String optionsJson) {
        NetOptions actual = NetOptions.from(optionsJson);
        return Result.failure(new UnsupportedOperationException("WebSocket transport is not available in this host build"))
                .parts(actual);
    }

    public String ws(String url, String optionsJson) {
        NetOptions actual = NetOptions.from(optionsJson);
        return Result.failure(new UnsupportedOperationException("WebSocket transport is not available in this host build"))
                .json(actual);
    }

    public String req(String url, String optionsJson) throws Exception {
        NetOptions options = NetOptions.from(optionsJson);
        HttpURLConnection connection = open(url, options);
        try {
            int code = connection.getResponseCode();
            updateCookies(connection, url, options);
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

    public CompletableFuture<StreamResult> requestStreamAsync(String url, NetOptions options) {
        ensureOpen();
        NetOptions actual = options == null ? NetOptions.defaults() : options;
        return CompletableFuture.supplyAsync(() -> {
            HttpURLConnection connection = null;
            try {
                connection = open(url, actual);
                int code = connection.getResponseCode();
                updateCookies(connection, url, actual);
                InputStream input = responseStream(connection, code);
                return new StreamResult(this, connection, input, code,
                        connection.getContentType(), responseHeaders(connection));
            } catch (Exception failure) {
                if (connection != null) release(connection);
                throw new CompletionException(failure);
            }
        }, STREAM_EXECUTOR);
    }

    public Net session() {
        ensureOpen();
        Map<String, String> jar = new ConcurrentHashMap<>();
        Cookies isolated = new Cookies() {
            @Override public String getCookie(String url) { return jar.get(url); }
            @Override public boolean setCookie(String url, String cookie) {
                if (url == null || cookie == null) return false;
                jar.put(url, cookie);
                return true;
            }
        };
        Net child = new Net(isolated, siteKey, this);
        children.add(child);
        return child;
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
            updateCookies(connection, url, options);
            return readText(responseStream(connection, code));
        } finally {
            release(connection);
        }
    }

    private HttpURLConnection open(String address, NetOptions options) throws Exception {
        ensureOpen();
        if (address == null || !(address.startsWith("http://") || address.startsWith("https://")))
            throw new IllegalArgumentException("Spider HTTP URL must use http or https");
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        active.add(connection);
        connection.setInstanceFollowRedirects(options.isRedirect());
        connection.setConnectTimeout(options.timeoutMs);
        connection.setReadTimeout(options.callTimeoutMs);
        connection.setRequestMethod(options.method);
        connection.setRequestProperty("User-Agent", getUserAgent());
        for (java.util.Iterator<String> keys = options.headers.keys(); keys.hasNext();) {
            String key = keys.next();
            Object value = options.headers.opt(key);
            if (value != null && value != JSONObject.NULL) connection.setRequestProperty(key, String.valueOf(value));
        }
        if (options.useCookies) {
            String cookie = getCookie(address);
            if (!cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
        }
        String requestBody = options.message();
        if (requestBody != null && allowsBody(options.method)) {
            if (options.getHeader().keySet().stream().noneMatch(key -> "Content-Type".equalsIgnoreCase(key))) {
                String contentType = "form".equalsIgnoreCase(options.getPostType())
                        ? "application/x-www-form-urlencoded; charset=utf-8"
                        : "text".equalsIgnoreCase(options.getPostType())
                        ? "text/plain; charset=utf-8" : "application/json; charset=utf-8";
                connection.setRequestProperty("Content-Type", contentType);
            }
            connection.setDoOutput(true);
            byte[] bytes = requestBody.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
        }
        return connection;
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

    private void updateCookies(HttpURLConnection connection, String url, NetOptions options) {
        if (!options.useCookies || cookies == null) return;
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

    private void release(HttpURLConnection connection) {
        if (connection == null) return;
        active.remove(connection);
        connection.disconnect();
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider Net is closed");
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (Net child : children) child.close();
        children.clear();
        for (HttpURLConnection connection : active) release(connection);
        active.clear();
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
