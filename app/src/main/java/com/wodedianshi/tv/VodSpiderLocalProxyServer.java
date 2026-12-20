package com.wodedianshi.tv;

import fi.iki.elonen.NanoHTTPD;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Enumeration;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * HTTP bridge for CatVod Java Spider proxy streams. Player URLs stay loopback;
 * CatVod proxyUrl(..., false) can request a LAN-reachable address.
 *
 * A playback integration registers one handler for an opaque session URL.
 * Every downstream GET is delegated to that handler with the original Range
 * and conditional request headers; the handler owns Spider-specific parameter
 * translation and returns a validated response whose stream is closed when
 * the local HTTP client finishes or cancels playback.
 */
public final class VodSpiderLocalProxyServer extends NanoHTTPD implements AutoCloseable {
    public interface ProxyHandler {
        /** Flattened decoded query parameters plus selected HTTP request headers. */
        VodSpiderProxyResponse open(Map<String, String> requestParams) throws Exception;
    }

    private static final String PATH_PREFIX = "/vod/";
    private static final String[] FORWARDED_REQUEST_HEADERS = {
            "range", "if-range", "if-none-match", "if-modified-since", "user-agent",
            "accept", "accept-encoding", "accept-language", "referer", "origin",
            "cookie", "authorization", "x-requested-with"
    };
    private static final String[] HOP_BY_HOP_HEADERS = {
            "connection", "transfer-encoding", "keep-alive", "proxy-authenticate",
            "proxy-authorization", "te", "trailer", "upgrade", "content-length"
    };

    private final Map<String, ProxyHandler> handlers = new ConcurrentHashMap<>();
    private volatile boolean closed;

    public VodSpiderLocalProxyServer() {
        super("0.0.0.0", 0);
    }

    public synchronized void startServer() throws IOException {
        if (closed) throw new IllegalStateException("proxy server is closed");
        if (!isAlive()) start(SOCKET_READ_TIMEOUT, false);
    }

    /** Registers a stream handler and returns a local URL suitable for Media3/LibVLC. */
    public String register(ProxyHandler handler) throws IOException {
        return register(Collections.emptyMap(), handler);
    }

    /**
     * Registers one Spider proxy route with source defaults. Per-request headers
     * override defaults using HTTP's case-insensitive field-name semantics.
     */
    public String register(Map<String, String> defaultHeaders, ProxyHandler handler)
            throws IOException {
        if (handler == null) throw new IllegalArgumentException("proxy handler is required");
        final Map<String, String> defaults = new java.util.LinkedHashMap<>();
        if (defaultHeaders != null) {
            for (Map.Entry<String, String> entry : defaultHeaders.entrySet()) {
                if (entry == null || entry.getKey() == null || entry.getValue() == null)
                    throw new IllegalArgumentException("proxy default headers must be non-null strings");
                defaults.put(entry.getKey(), entry.getValue());
            }
        }
        startServer();
        String token = UUID.randomUUID().toString().replace("-", "");
        handlers.put(token, requestParams -> handler.open(
                VodRequestHeaders.merge(defaults, requestParams)));
        return "http://127.0.0.1:" + getListeningPort() + PATH_PREFIX + token;
    }

    /**
     * Rewrites a registered loopback URL to this device's active private IPv4
     * address for CatVod's documented local=false proxyUrl mode.
     */
    static String toLanUrl(String localUrl, String lanAddress) {
        if (localUrl == null || lanAddress == null || lanAddress.trim().isEmpty())
            throw new IllegalArgumentException("proxy URL and LAN address are required");
        try {
            URI source = new URI(localUrl);
            if (!"http".equalsIgnoreCase(source.getScheme()) || source.getPort() < 1
                    || source.getPath() == null || !source.getPath().startsWith(PATH_PREFIX))
                throw new IllegalArgumentException("invalid registered Spider proxy URL");
            return new URI("http", null, lanAddress, source.getPort(),
                    source.getPath(), source.getQuery(), null).toString();
        } catch (URISyntaxException failure) {
            throw new IllegalArgumentException("invalid registered Spider proxy URL", failure);
        }
    }

    /** Returns an active non-loopback private IPv4 address for LAN proxy clients. */
    static String getLanAddress() throws IOException {
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces == null) throw new IOException("No network interfaces are available");
        String fallback = null;
        while (interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            try {
                if (!network.isUp() || network.isLoopback()) continue;
            } catch (IOException ignored) {
                continue;
            }
            Enumeration<InetAddress> addresses = network.getInetAddresses();
            while (addresses.hasMoreElements()) {
                InetAddress address = addresses.nextElement();
                if (!(address instanceof Inet4Address) || address.isLoopbackAddress()
                        || address.isLinkLocalAddress() || !address.isSiteLocalAddress()) continue;
                String value = address.getHostAddress();
                String name = network.getName() == null ? "" : network.getName().toLowerCase(Locale.ROOT);
                if (name.startsWith("wlan") || name.startsWith("wifi")
                        || name.startsWith("eth") || name.startsWith("en")) return value;
                if (fallback == null) fallback = value;
            }
        }
        if (fallback != null) return fallback;
        throw new IOException("No active private IPv4 address is available for LAN proxy mode");
    }

    /** Removes a previously registered URL. Safe to call more than once. */
    public void unregister(String localUrl) {
        if (localUrl == null) return;
        int marker = localUrl.lastIndexOf(PATH_PREFIX);
        if (marker < 0) return;
        String token = localUrl.substring(marker + PATH_PREFIX.length());
        int query = token.indexOf('?');
        if (query >= 0) token = token.substring(0, query);
        handlers.remove(token);
    }

    @Override public Response serve(IHTTPSession session) {
        if (closed) return textResponse(Response.Status.SERVICE_UNAVAILABLE, "proxy closed");
        if (session == null || session.getMethod() != Method.GET && session.getMethod() != Method.HEAD) {
            return textResponse(Response.Status.METHOD_NOT_ALLOWED, "GET/HEAD required");
        }
        String path = session.getUri();
        if (path == null || !path.startsWith(PATH_PREFIX)) {
            return textResponse(Response.Status.NOT_FOUND, "proxy route not found");
        }
        String token = path.substring(PATH_PREFIX.length());
        ProxyHandler handler = handlers.get(token);
        if (handler == null) return textResponse(Response.Status.NOT_FOUND, "proxy session expired");

        try {
            Map<String, String> requestParams = new java.util.LinkedHashMap<>();
            if (session.getParms() != null) requestParams.putAll(session.getParms());
            requestParams.putAll(copyRequestHeaders(session.getHeaders()));
            VodSpiderProxyResponse upstream = handler.open(Collections.unmodifiableMap(requestParams));
            if (upstream == null) return textResponse(Response.Status.INTERNAL_ERROR, "empty Spider response");
            return adapt(upstream, session.getMethod() == Method.HEAD);
        } catch (Exception failure) {
            return textResponse(statusFor(502), "Spider proxy request failed");
        }
    }

    private static Response adapt(VodSpiderProxyResponse upstream, boolean head) throws IOException {
        Response.IStatus status = statusFor(upstream.getStatusCode());
        if (status == null) {
            upstream.close();
            return textResponse(statusFor(502), "unsupported upstream HTTP status");
        }

        InputStream body = upstream.getBody();
        long contentLength = parseContentLength(upstream.getHeaders());
        Response response;
        if (head) {
            upstream.close();
            response = newFixedLengthResponse(status, upstream.getContentType(), new ByteArrayInputStream(new byte[0]), 0);
            // HEAD has no body, but must advertise the GET representation length.
            if (contentLength >= 0) response.addHeader("Content-Length", Long.toString(contentLength));
        } else {
            InputStream owned = new FilterInputStream(body) {
                private boolean streamClosed;
                @Override public void close() throws IOException {
                    if (streamClosed) return;
                    streamClosed = true;
                    upstream.close();
                }
            };
            response = contentLength >= 0
                    ? newFixedLengthResponse(status, upstream.getContentType(), owned, contentLength)
                    : newChunkedResponse(status, upstream.getContentType(), owned);
        }

        for (Map.Entry<String, String> header : upstream.getHeaders().entrySet()) {
            if (!isHopByHop(header.getKey())) response.addHeader(header.getKey(), header.getValue());
        }
        return response;
    }

    private static Response.IStatus statusFor(int code) {
        Response.Status known = Response.Status.lookup(code);
        if (known != null) return known;
        // NanoHTTPD 2.3.1 omits several valid HTTP statuses such as 502/504.
        if (code < 100 || code > 599) return null;
        final String reason;
        switch (code) {
            case 502: reason = "Bad Gateway"; break;
            case 504: reason = "Gateway Timeout"; break;
            case 507: reason = "Insufficient Storage"; break;
            default: reason = "Upstream Status";
        }
        return new Response.IStatus() {
            @Override public String getDescription() { return code + " " + reason; }
            @Override public int getRequestStatus() { return code; }
        };
    }

    private static long parseContentLength(Map<String, String> headers) {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if ("content-length".equals(entry.getKey().toLowerCase(Locale.ROOT))) {
                try {
                    long length = Long.parseLong(entry.getValue());
                    return length >= 0 ? length : -1;
                } catch (Exception ignored) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private static boolean isHopByHop(String name) {
        if (name == null) return true;
        for (String blocked : HOP_BY_HOP_HEADERS) if (blocked.equalsIgnoreCase(name)) return true;
        return false;
    }

    private static Map<String, String> copyRequestHeaders(Map<String, String> source) {
        if (source == null || source.isEmpty()) return Collections.emptyMap();
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (String allowed : FORWARDED_REQUEST_HEADERS) {
            for (Map.Entry<String, String> entry : source.entrySet()) {
                if (allowed.equalsIgnoreCase(entry.getKey()) && entry.getValue() != null) {
                    result.put(allowed, entry.getValue());
                    break;
                }
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static Response textResponse(Response.IStatus status, String message) {
        return newFixedLengthResponse(status, "text/plain; charset=utf-8", message);
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        handlers.clear();
        if (isAlive()) stop();
    }
}
