package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bounded HTTP capability for TVBox/CatVod Spider hosts.
 *
 * Requests are explicit: no process-wide CookieHandler, implicit cookie jar,
 * automatic redirects, or Android objects are exposed to remote extensions.
 * Cookies and sessions are carried by caller-owned headers/session state.
 */
public final class VodSpiderHttpClient {
    public static final int DEFAULT_MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    public static final int MAX_RESPONSE_BYTES = 32 * 1024 * 1024;
    public static final int MAX_HEADERS = 32;
    public static final int MAX_HEADER_VALUE_CHARS = 4096;

    public static final class Response {
        public final int statusCode;
        public final String finalUrl;
        public final String contentType;
        public final Map<String, String> headers;
        public final byte[] body;

        private Response(int statusCode, String finalUrl, String contentType,
                         Map<String, String> headers, byte[] body) {
            this.statusCode = statusCode;
            this.finalUrl = finalUrl;
            this.contentType = contentType;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.body = body;
        }

        public String bodyUtf8() throws java.io.UnsupportedEncodingException {
            return new String(body, "UTF-8");
        }
    }

    private static final okhttp3.OkHttpClient STREAM_CLIENT =
            new okhttp3.OkHttpClient.Builder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .retryOnConnectionFailure(false)
                    .build();

    private VodSpiderHttpClient() {}

    /** Backwards-compatible GET entry point. */
    public static Response get(String address, Map<String, String> requestHeaders,
                               int timeoutMs, int maxResponseBytes) throws Exception {
        return request(address, "GET", requestHeaders, null, null, timeoutMs, maxResponseBytes);
    }

    /** GET with bounded, manually validated HTTP redirects (for remote Spider JAR downloads). */
    public static Response getFollowingRedirects(String address, Map<String, String> requestHeaders,
                                                  int timeoutMs, int maxResponseBytes) throws Exception {
        String current = address;
        Map<String, String> hopHeaders = requestHeaders == null
                ? Collections.emptyMap() : new LinkedHashMap<>(requestHeaders);
        for (int hop = 0; hop <= 5; hop++) {
            Response response = get(current, hopHeaders, timeoutMs, maxResponseBytes);
            if (response.statusCode < 300 || response.statusCode >= 400) return response;
            String location = null;
            for (Map.Entry<String, String> header : response.headers.entrySet()) {
                if ("location".equalsIgnoreCase(header.getKey())) {
                    location = header.getValue();
                    break;
                }
            }
            if (location == null || location.trim().isEmpty())
                throw new java.io.IOException("Spider JAR redirect omitted Location");
            if (hop == 5) throw new java.io.IOException("Spider JAR redirect limit exceeded");
            URI previous = URI.create(current);
            URI next = previous.resolve(location.trim()).normalize();
            // Validate every hop before making the next request. Strip credentials
            // when a public artifact host redirects to a different CDN origin.
            current = validateHttpUrl(next.toString()).toString();
            if (!sameOrigin(previous, next)) {
                hopHeaders = withoutCredentials(hopHeaders);
            }
        }
        throw new java.io.IOException("Spider JAR redirect limit exceeded");
    }

    /**
     * Executes a bounded GET, POST, or HEAD request.
     *
     * The optional Proxy is supplied per request; it never changes process-wide networking.
     * Redirects remain visible as 3xx so the host can validate each destination before following.
     * POST bodies are byte-exact and are never silently converted to form data.
     */
    public static Response request(String address, String method,
                                   Map<String, String> requestHeaders, byte[] requestBody,
                                   Proxy proxy, int timeoutMs, int maxResponseBytes) throws Exception {
        URI uri = validateHttpUrl(address);
        validateTimeout(timeoutMs);
        validateMaxBytes(maxResponseBytes);
        Map<String, String> safeHeaders = validateHeaders(requestHeaders);
        String verb = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
        if (!("GET".equals(verb) || "POST".equals(verb) || "HEAD".equals(verb)))
            throw new IllegalArgumentException("Spider HTTP method must be GET, POST, or HEAD");
        if (!"POST".equals(verb) && requestBody != null && requestBody.length != 0)
            throw new IllegalArgumentException("only POST may carry a Spider request body");
        if (requestBody != null && requestBody.length > MAX_RESPONSE_BYTES)
            throw new IllegalArgumentException("Spider request body exceeds 32 MiB");

        HttpURLConnection connection = null;
        try {
            URL url = uri.toURL();
            connection = (HttpURLConnection) (proxy == null
                    ? url.openConnection() : url.openConnection(proxy));
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod(verb);
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "MyTV-VOD-SpiderHost/1");
            for (Map.Entry<String, String> header : safeHeaders.entrySet())
                connection.setRequestProperty(header.getKey(), header.getValue());

            if ("POST".equals(verb)) {
                byte[] body = requestBody == null ? new byte[0] : requestBody;
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                    output.flush();
                }
            }

            int status = connection.getResponseCode();
            Map<String, String> responseHeaders = copyResponseHeaders(connection);
            String contentType = connection.getContentType();
            InputStream stream = status >= 400 ? connection.getErrorStream()
                    : ("HEAD".equals(verb) ? null : connection.getInputStream());
            byte[] body = stream == null ? new byte[0] : readBounded(stream, maxResponseBytes);
            return new Response(status, uri.toString(), contentType, responseHeaders, body);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * Cancellation token for an HTTP stream while execute() is still waiting for
     * response headers. Once a response is returned, ownership moves to StreamResponse.
     */
    public static final class StreamRequestHandle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private okhttp3.Call activeCall;

        public synchronized void cancel() {
            cancelled.set(true);
            if (activeCall != null) activeCall.cancel();
        }

        public boolean isCancelled() { return cancelled.get(); }

        private synchronized void attach(okhttp3.Call call) {
            activeCall = call;
            if (cancelled.get()) call.cancel();
        }

        /** Atomically hand a completed open from the pending token to the response. */
        private synchronized boolean complete(okhttp3.Call call) {
            if (cancelled.get()) {
                if (activeCall == call) activeCall = null;
                call.cancel();
                return false;
            }
            if (activeCall == call) activeCall = null;
            return true;
        }

        private synchronized void detach(okhttp3.Call call) {
            if (activeCall == call) activeCall = null;
        }
    }

    public static StreamRequestHandle newStreamRequestHandle() {
        return new StreamRequestHandle();
    }

    /**
     * A live upstream response. The connection remains owned until close(), so media
     * bodies are never buffered into memory and Range requests can be passed through.
     */
    public static final class StreamResponse implements AutoCloseable {
        public final int statusCode;
        public final String finalUrl;
        public final String contentType;
        public final Map<String, String> headers;
        public final List<String> setCookieHeaders;
        /** All Set-Cookie values encountered during redirects and on the final response. */
        public final List<String> cookieUpdateHeaders;
        /** URL that issued each corresponding cookie update; indices align with cookieUpdateHeaders. */
        public final List<String> cookieUpdateUrls;
        private final okhttp3.Call call;
        private final okhttp3.Response response;
        private final InputStream body;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private StreamResponse(int statusCode, String finalUrl, String contentType,
                               Map<String, String> headers, List<String> setCookieHeaders,
                               List<String> cookieUpdateHeaders, List<String> cookieUpdateUrls,
                               okhttp3.Call call, okhttp3.Response response, InputStream body) {
            this.statusCode = statusCode;
            this.finalUrl = finalUrl;
            this.contentType = contentType;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.setCookieHeaders = Collections.unmodifiableList(new ArrayList<>(setCookieHeaders));
            this.cookieUpdateHeaders = Collections.unmodifiableList(new ArrayList<>(cookieUpdateHeaders));
            this.cookieUpdateUrls = Collections.unmodifiableList(new ArrayList<>(cookieUpdateUrls));
            if (this.cookieUpdateHeaders.size() != this.cookieUpdateUrls.size())
                throw new IllegalArgumentException("Spider cookie update URL/header count mismatch");
            this.call = call;
            this.response = response;
            this.body = body;
        }

        /** Read one bounded chunk; exposed to Chaquopy as a Python file-like read(size). */
        public byte[] read(int maxBytes) throws java.io.IOException {
            if (maxBytes < 1 || maxBytes > 1024 * 1024)
                throw new IllegalArgumentException("Spider stream read size must be 1..1 MiB");
            if (closed.get()) return new byte[0];
            byte[] buffer = new byte[maxBytes];
            int count;
            try {
                count = body.read(buffer);
            } catch (java.io.IOException failure) {
                close();
                throw failure;
            }
            if (count < 0) {
                close();
                return new byte[0];
            }
            return count == buffer.length ? buffer
                    : java.util.Arrays.copyOf(buffer, count);
        }

        /** Returns a player-owned view; closing it cancels the underlying OkHttp Call. */
        public InputStream body() {
            if (closed.get()) throw new IllegalStateException("Spider stream is closed");
            return new java.io.FilterInputStream(body) {
                private final AtomicBoolean streamClosed = new AtomicBoolean(false);
                @Override public void close() throws java.io.IOException {
                    if (streamClosed.compareAndSet(false, true))
                        StreamResponse.this.close();
                }
            };
        }

        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            // Call.cancel() is the cancellation handle: it closes the active socket
            // even when another thread is blocked in ResponseBody.byteStream().read().
            call.cancel();
            try { response.close(); } catch (Exception ignored) { }
        }
    }

    /**
     * Opens a media GET without reading or limiting the response body.
     * Callers must close the returned response when playback releases the route.
     * Redirects are deliberately returned to the caller for destination re-validation.
     */
    public static StreamResponse openStream(String address, Map<String, String> requestHeaders,
                                            Proxy proxy, int timeoutMs) throws Exception {
        return openStream(address, "GET", requestHeaders, null, proxy, timeoutMs);
    }

    public static StreamResponse openStream(String address, String method,
            Map<String, String> requestHeaders, byte[] requestBody,
            Proxy proxy, int timeoutMs) throws Exception {
        return openStream(address, method, requestHeaders, requestBody, proxy, timeoutMs, null);
    }

    public static StreamResponse openStream(String address, String method,
            Map<String, String> requestHeaders, byte[] requestBody,
            Proxy proxy, int timeoutMs, StreamRequestHandle requestHandle) throws Exception {
        if (requestHandle != null && requestHandle.isCancelled())
            throw new java.io.IOException("Spider media request cancelled");
        URI uri = validateHttpUrl(address);
        validateTimeout(timeoutMs);
        Map<String, String> safeHeaders = validateHeaders(requestHeaders);
        String verb = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
        boolean bodyMethod = "POST".equals(verb) || "PUT".equals(verb)
                || "PATCH".equals(verb) || "DELETE".equals(verb);
        boolean supportedMethod = bodyMethod || "GET".equals(verb)
                || "HEAD".equals(verb) || "OPTIONS".equals(verb);
        if (!supportedMethod)
            throw new IllegalArgumentException("Unsupported Spider HTTP method");
        if (!bodyMethod && requestBody != null && requestBody.length != 0)
            throw new IllegalArgumentException("Spider HTTP method cannot carry a request body");
        if (requestBody != null && requestBody.length > MAX_RESPONSE_BYTES)
            throw new IllegalArgumentException("Spider request body exceeds 32 MiB");
        okhttp3.OkHttpClient.Builder clientBuilder = STREAM_CLIENT.newBuilder()
                .connectTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        if (proxy != null) clientBuilder.proxy(proxy);
        okhttp3.OkHttpClient client = clientBuilder.build();
        okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .url(uri.toString())
                .method(verb, bodyMethod && (requestBody != null
                        || "POST".equals(verb) || "PUT".equals(verb) || "PATCH".equals(verb))
                        ? okhttp3.RequestBody.create(null,
                                requestBody == null ? new byte[0] : requestBody)
                        : null)
                .header("Accept-Encoding", "identity")
                .header("User-Agent", "MyTV-VOD-SpiderHost/1");
        for (Map.Entry<String, String> header : safeHeaders.entrySet())
            requestBuilder.header(header.getKey(), header.getValue());

        okhttp3.Call call = client.newCall(requestBuilder.build());
        if (requestHandle != null) requestHandle.attach(call);
        okhttp3.Response response = null;
        try {
            response = call.execute();
            if (requestHandle != null && requestHandle.isCancelled())
                throw new java.io.IOException("Spider media request cancelled");
            okhttp3.ResponseBody responseBody = response.body();
            InputStream stream = responseBody == null
                    ? new java.io.ByteArrayInputStream(new byte[0])
                    : responseBody.byteStream();
            LinkedHashMap<String, String> responseHeaders = new LinkedHashMap<>();
            for (int i = 0; i < response.headers().size(); i++) {
                String name = response.headers().name(i);
                String value = response.headers().value(i);
                String previous = responseHeaders.get(name);
                responseHeaders.put(name, previous == null ? value : previous + "\n" + value);
            }
            List<String> setCookies = response.headers("Set-Cookie");
            String responseUrl = response.request().url().toString();
            StreamResponse result = new StreamResponse(response.code(), responseUrl,
                    response.header("Content-Type"), responseHeaders,
                    setCookies, setCookies,
                    Collections.nCopies(setCookies.size(), responseUrl),
                    call, response, stream);
            if (requestHandle != null && !requestHandle.complete(call)) {
                result.close();
                throw new java.io.IOException("Spider media request cancelled");
            }
            return result;
        } catch (Exception failure) {
            if (requestHandle != null) requestHandle.detach(call);
            call.cancel();
            if (response != null) response.close();
            throw failure;
        }
    }

    /**
     * Follows a small number of HTTP redirects while re-validating every destination.
     * Credentials are stripped when a redirect crosses an origin boundary.
     */
    public static StreamResponse openStreamFollowingRedirects(String address,
            Map<String, String> requestHeaders, Proxy proxy, int timeoutMs) throws Exception {
        return openStreamFollowingRedirects(address, "GET", requestHeaders, null, proxy, timeoutMs);
    }

    public static StreamResponse openStreamFollowingRedirects(String address, String method,
            Map<String, String> requestHeaders, byte[] requestBody,
            Proxy proxy, int timeoutMs) throws Exception {
        return openStreamFollowingRedirects(address, method, requestHeaders, requestBody,
                proxy, timeoutMs, null);
    }

    public static StreamResponse openStreamFollowingRedirects(String address, String method,
            Map<String, String> requestHeaders, byte[] requestBody,
            Proxy proxy, int timeoutMs, StreamRequestHandle requestHandle) throws Exception {
        String current = address;
        String verb = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
        byte[] body = requestBody;
        Map<String, String> headers = requestHeaders == null
                ? Collections.<String, String>emptyMap()
                : new LinkedHashMap<>(requestHeaders);
        List<okhttp3.Cookie> redirectCookies = new ArrayList<>();
        List<String> cookieUpdateHeaders = new ArrayList<>();
        List<String> cookieUpdateUrls = new ArrayList<>();
        for (int hop = 0; hop <= 5; hop++) {
            if (requestHandle != null && requestHandle.isCancelled())
                throw new java.io.IOException("Spider media request cancelled");
            okhttp3.HttpUrl currentUrl = okhttp3.HttpUrl.parse(current);
            if (currentUrl != null && !redirectCookies.isEmpty()) {
                headers = withRedirectCookies(headers, currentUrl, redirectCookies);
            }
            StreamResponse response = openStream(current, verb, headers, body, proxy, timeoutMs, requestHandle);
            if (response.statusCode < 300 || response.statusCode >= 400) {
                if (cookieUpdateHeaders.isEmpty()) return response;
                cookieUpdateHeaders.addAll(response.cookieUpdateHeaders);
                cookieUpdateUrls.addAll(response.cookieUpdateUrls);
                return new StreamResponse(response.statusCode, response.finalUrl,
                        response.contentType, response.headers, response.setCookieHeaders,
                        cookieUpdateHeaders, cookieUpdateUrls,
                        response.call, response.response, response.body);
            }
            int status = response.statusCode;
            String location = null;
            for (Map.Entry<String, String> entry : response.headers.entrySet()) {
                if ("location".equalsIgnoreCase(entry.getKey())) {
                    location = entry.getValue();
                    break;
                }
            }
            okhttp3.HttpUrl responseUrl = okhttp3.HttpUrl.parse(current);
            if (responseUrl != null) {
                for (String setCookie : response.setCookieHeaders) {
                    cookieUpdateHeaders.add(setCookie);
                    cookieUpdateUrls.add(response.finalUrl);
                    okhttp3.Cookie parsed = okhttp3.Cookie.parse(responseUrl, setCookie);
                    if (parsed != null) {
                        redirectCookies.removeIf(existing -> existing.name().equals(parsed.name())
                                && existing.domain().equals(parsed.domain())
                                && existing.path().equals(parsed.path()));
                        redirectCookies.add(parsed);
                    }
                }
            }
            response.close();
            if (requestHandle != null && requestHandle.isCancelled())
                throw new java.io.IOException("Spider media request cancelled");
            if (location == null || location.trim().isEmpty()
                    || !(status == 301 || status == 302 || status == 303
                    || status == 307 || status == 308))
                throw new java.io.IOException("Spider media redirect is invalid");
            if (hop == 5) throw new java.io.IOException("Spider media redirect limit exceeded");
            URI previous = validateHttpUrl(current);
            URI next = validateHttpUrl(previous.resolve(location.trim()).normalize().toString());
            if (!sameOrigin(previous, next)) headers = withoutCredentials(headers);
            if (status == 303 || ((status == 301 || status == 302) && "POST".equals(verb))) {
                verb = "GET";
                body = null;
            }
            current = next.toString();
        }
        throw new java.io.IOException("Spider media redirect limit exceeded");
    }

    /** Applies only cookies set by validated redirect responses and matching the next URL. */
    private static Map<String, String> withRedirectCookies(Map<String, String> headers,
            okhttp3.HttpUrl target, List<okhttp3.Cookie> redirectCookies) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>(headers);
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        String explicit = null;
        for (Map.Entry<String, String> entry : result.entrySet()) {
            if ("cookie".equalsIgnoreCase(entry.getKey())) {
                explicit = entry.getValue();
                break;
            }
        }
        if (explicit != null) {
            for (String pair : explicit.split(";")) {
                int separator = pair.indexOf('=');
                if (separator > 0) values.put(pair.substring(0, separator).trim(),
                        pair.substring(separator + 1).trim());
            }
        }
        long now = System.currentTimeMillis();
        for (okhttp3.Cookie cookie : redirectCookies) {
            if (cookie.expiresAt() > now && cookie.matches(target)) {
                values.put(cookie.name(), cookie.value());
            }
        }
        if (!values.isEmpty()) {
            StringBuilder cookieHeader = new StringBuilder();
            for (Map.Entry<String, String> entry : values.entrySet()) {
                if (cookieHeader.length() > 0) cookieHeader.append("; ");
                cookieHeader.append(entry.getKey()).append('=').append(entry.getValue());
            }
            String cookieKey = null;
            for (String key : result.keySet()) {
                if ("cookie".equalsIgnoreCase(key)) { cookieKey = key; break; }
            }
            if (cookieKey != null) result.remove(cookieKey);
            result.put("Cookie", cookieHeader.toString());
        }
        return result;
    }

    /** URL policy is public for deterministic validation tests and redirect re-checks. */
    static URI validateHttpUrl(String address) {
        if (address == null || address.trim().isEmpty() || address.length() > 8192)
            throw new IllegalArgumentException("Spider request URL is empty or too long");
        final URI uri;
        try {
            uri = URI.create(address.trim()).normalize();
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("invalid Spider request URL", invalid);
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (host == null || uri.getUserInfo() != null || uri.getFragment() != null
                || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Spider requests require credential-free HTTP(S) URLs");
        }
        // Spider sources frequently expose APIs and media on a user's LAN,
        // NAS or loopback proxy. Explicitly configured HTTP(S) destinations
        // must remain reachable; do not silently impose a public-network-only
        // policy on the playback transport.
        return uri;
    }

    private static void validateTimeout(int timeoutMs) {
        if (timeoutMs < 500 || timeoutMs > 15000)
            throw new IllegalArgumentException("Spider HTTP timeout must be 500..15000 ms");
    }

    private static void validateMaxBytes(int maxBytes) {
        if (maxBytes < 1 || maxBytes > MAX_RESPONSE_BYTES)
            throw new IllegalArgumentException("Spider response limit must be 1..32 MiB");
    }

    private static boolean sameOrigin(URI left, URI right) {
        if (left == null || right == null) return false;
        String leftScheme = left.getScheme(), rightScheme = right.getScheme();
        String leftHost = left.getHost(), rightHost = right.getHost();
        int leftPort = left.getPort() >= 0 ? left.getPort()
                : ("https".equalsIgnoreCase(leftScheme) ? 443 : 80);
        int rightPort = right.getPort() >= 0 ? right.getPort()
                : ("https".equalsIgnoreCase(rightScheme) ? 443 : 80);
        return leftScheme != null && leftHost != null && rightScheme != null && rightHost != null
                && leftScheme.equalsIgnoreCase(rightScheme)
                && leftHost.equalsIgnoreCase(rightHost) && leftPort == rightPort;
    }

    /** Removes authentication material before a request crosses an origin boundary. */
    static Map<String, String> headersForOrigin(String sourceUrl, String targetUrl,
                                                Map<String, String> headers) throws Exception {
        URI source = validateHttpUrl(sourceUrl);
        URI target = validateHttpUrl(targetUrl);
        Map<String, String> safe = validateHeaders(headers);
        return sameOrigin(source, target) ? safe : withoutCredentials(safe);
    }

    private static Map<String, String> withoutCredentials(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return Collections.emptyMap();
        LinkedHashMap<String, String> safe = new LinkedHashMap<>();
        for (Map.Entry<String, String> header : headers.entrySet()) {
            String name = header.getKey() == null ? "" : header.getKey().toLowerCase(Locale.ROOT);
            // Include common custom token/key headers, not just the standard HTTP
            // Authorization and Cookie fields used by generic redirect handlers.
            if (name.contains("authorization") || name.contains("cookie")
                    || name.contains("token") || name.contains("secret")
                    || name.contains("api-key") || name.contains("apikey")
                    || name.endsWith("-key") || name.equals("key")
                    || name.contains("signature")) continue;
            safe.put(header.getKey(), header.getValue());
        }
        return safe.isEmpty() ? Collections.<String, String>emptyMap() : safe;
    }

    static Map<String, String> validateHeaders(Map<String, String> input) {
        if (input == null || input.isEmpty()) return Collections.emptyMap();
        if (input.size() > MAX_HEADERS)
            throw new IllegalArgumentException("too many Spider request headers");
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : input.entrySet()) {
            String name = entry.getKey() == null ? "" : entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue();
            if (name.isEmpty() || name.length() > 128 || value.length() > MAX_HEADER_VALUE_CHARS
                    || !name.matches("[-A-Za-z0-9!#$%&'*+.^_|~]+")
                    || hasControl(name) || hasControl(value))
                throw new IllegalArgumentException("invalid Spider request header");
            String lower = name.toLowerCase(Locale.ROOT);
            if ("host".equals(lower) || "connection".equals(lower)
                    || "content-length".equals(lower) || "transfer-encoding".equals(lower)
                    || "proxy-authorization".equals(lower))
                throw new IllegalArgumentException("restricted Spider request header: " + name);
            result.put(name, value);
        }
        return result;
    }

    private static Map<String, String> copyResponseHeaders(HttpURLConnection connection) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, java.util.List<String>> entry : connection.getHeaderFields().entrySet()) {
            String name = entry.getKey();
            if (name == null || name.length() > 128 || result.size() >= 64
                    || entry.getValue() == null || entry.getValue().isEmpty()) continue;
            String value;
            if ("set-cookie".equalsIgnoreCase(name)) {
                StringBuilder joined=new StringBuilder();
                for(String part:entry.getValue()) {
                    if(part==null||part.length()>MAX_HEADER_VALUE_CHARS||hasControl(part))continue;
                    if(joined.length()>0)joined.append('\n');
                    joined.append(part);
                }
                value=joined.toString();
            } else value=entry.getValue().get(0);
            if (value != null && value.length() <= MAX_HEADER_VALUE_CHARS
                    && !hasControl(name) && (!hasControl(value) || "set-cookie".equalsIgnoreCase(name))) result.put(name, value);
        }
        return result;
    }

    private static byte[] readBounded(InputStream input, int maxBytes) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted())
                    throw new java.io.InterruptedIOException("Spider HTTP request cancelled");
                if (out.size() > maxBytes - count)
                    throw new java.io.IOException("Spider HTTP response exceeds configured limit");
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }

    private static boolean hasControl(String value) {
        for (int i = 0; i < value.length(); i++)
            if (Character.isISOControl(value.charAt(i))) return true;
        return false;
    }
}
