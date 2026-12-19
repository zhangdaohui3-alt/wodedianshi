package com.wodedianshi.tv;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Validated CatVod Java proxy response.
 *
 * Supports both documented CatVod forms:
 *  - [status, mime, InputStream, optional headers]
 *  - NanoHTTPD.Response (adapted reflectively to avoid a hard host dependency).
 *
 * The stream remains owned by the playback proxy and must be closed when the
 * downstream player finishes or cancels the request.
 */
public final class VodSpiderProxyResponse implements Closeable {
    private static final String[] NANO_HTTPD_FORWARD_HEADERS = {
            "Accept-Ranges",
            "Content-Range",
            "Content-Length",
            "Content-Encoding",
            "Cache-Control",
            "ETag",
            "Last-Modified",
            "Location",
            "Content-Disposition",
            "Expires",
            "Vary"
    };

    private final int statusCode;
    private final String contentType;
    private final InputStream body;
    private final Map<String, String> headers;
    private volatile boolean closed;

    private VodSpiderProxyResponse(int statusCode, String contentType,
                                   InputStream body, Map<String, String> headers) {
        this.statusCode = statusCode;
        this.contentType = contentType;
        this.body = body;
        this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
    }

    public static VodSpiderProxyResponse from(Object raw) {
        if (raw instanceof Object[]) return fromTuple((Object[]) raw);
        // Some legacy Java Spider implementations expose the same tuple as a
        // List. The runtime already recognizes List-based 404 responses, so
        // normalize both forms before validating status/MIME/stream ownership.
        if (raw instanceof List) return fromTuple(((List<?>) raw).toArray());
        if (raw == null) throw new IllegalArgumentException("CatVod proxy response is null");
        return fromNanoHttpResponse(raw);
    }

    private static VodSpiderProxyResponse fromTuple(Object[] values) {
        if (values.length < 3 || values.length > 4) {
            throw new IllegalArgumentException("CatVod proxy response must contain 3 or 4 fields");
        }
        int status = numericStatus(values[0]);
        String mime = requiredMime(values[1]);
        if (!(values[2] instanceof InputStream)) {
            throw new IllegalArgumentException("CatVod Java proxy body must be an InputStream");
        }
        InputStream body = (InputStream) values[2];
        try {
            Map<String, String> headers = values.length == 4
                    ? copyHeaders(values[3], true) : new LinkedHashMap<>();
            return new VodSpiderProxyResponse(status, mime, body, headers);
        } catch (RuntimeException | Error failure) {
            closeQuietly(body);
            throw failure;
        }
    }

    /**
     * NanoHTTPD 2.3.1 Response exposes getHeader(String), not getHeaders().
     * Read the media/transport headers through its public accessor rather than
     * reflecting its private backing map. Tuple responses retain their full map.
     */
    private static VodSpiderProxyResponse fromNanoHttpResponse(Object response) {
        try {
            Object statusValue = invokeNoArg(response, "getStatus");
            int status = numericStatus(statusValue);
            String mime = requiredMime(invokeNoArg(response, "getMimeType"));
            Object data = invokeNoArg(response, "getData");
            if (!(data instanceof InputStream)) {
                throw new IllegalArgumentException("NanoHTTPD.Response data must be an InputStream");
            }
            InputStream body = (InputStream) data;
            try {
                Map<String, String> headers = readNanoHttpHeaders(response);
                return new VodSpiderProxyResponse(status, mime, body, headers);
            } catch (Exception | Error failure) {
                closeQuietly(body);
                throw failure;
            }
        } catch (IllegalArgumentException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalArgumentException(
                    "Unsupported CatVod proxy response; expected NanoHTTPD.Response accessors",
                    failure);
        }
    }

    private static Map<String, String> readNanoHttpHeaders(Object response) throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        Method getter;
        try {
            getter = response.getClass().getMethod("getHeader", String.class);
        } catch (NoSuchMethodException unsupportedApi) {
            // Never silently downgrade a streaming response by dropping Range
            // and validator headers. Unsupported response APIs must fail closed.
            throw new IllegalArgumentException(
                    "NanoHTTPD.Response must expose getHeader(String)", unsupportedApi);
        }
        for (String name : NANO_HTTPD_FORWARD_HEADERS) {
            Object value;
            try {
                value = getter.invoke(response, name);
            } catch (InvocationTargetException failure) {
                Throwable cause = failure.getCause();
                if (cause instanceof Exception) throw (Exception) cause;
                throw failure;
            }
            if (value instanceof String && !((String) value).isEmpty()) {
                headers.put(name, (String) value);
            }
        }
        return headers;
    }

    private static void closeQuietly(InputStream body) {
        if (body == null) return;
        try {
            body.close();
        } catch (IOException ignored) {
            // Preserve the original adaptation error while still attempting release.
        }
    }

    private static Object invokeNoArg(Object target, String name) throws Exception {
        Method method = target.getClass().getMethod(name);
        try {
            return method.invoke(target);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw failure;
        }
    }

    private static int numericStatus(Object value) {
        Object candidate = value;
        if (!(candidate instanceof Number) && candidate != null) {
            try {
                candidate = invokeNoArg(candidate, "getRequestStatus");
            } catch (Exception ignored) {
                // Report a stable contract error below.
            }
        }
        if (!(candidate instanceof Number)) {
            throw new IllegalArgumentException("CatVod proxy status must be numeric or expose getRequestStatus()");
        }
        int status = ((Number) candidate).intValue();
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("CatVod proxy status is outside HTTP range");
        }
        return status;
    }

    private static String requiredMime(Object value) {
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException("CatVod proxy MIME type is required");
        }
        return ((String) value).trim();
    }

    private static Map<String, String> copyHeaders(Object raw, boolean optional) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (raw == null && optional) return headers;
        if (!(raw instanceof Map)) {
            if (optional && raw == null) return headers;
            throw new IllegalArgumentException("CatVod proxy headers must be a Map");
        }
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) {
            if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String)) {
                throw new IllegalArgumentException("CatVod proxy header names and values must be strings");
            }
            String name = ((String) entry.getKey()).trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("CatVod proxy header name cannot be empty");
            }
            headers.put(name, (String) entry.getValue());
        }
        return headers;
    }

    public int getStatusCode() { return statusCode; }
    public String getContentType() { return contentType; }
    public InputStream getBody() {
        if (closed) throw new IllegalStateException("CatVod proxy response is closed");
        return body;
    }
    public Map<String, String> getHeaders() { return headers; }

    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        body.close();
    }
}
