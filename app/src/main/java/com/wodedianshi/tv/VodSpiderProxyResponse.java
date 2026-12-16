package com.wodedianshi.tv;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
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
        Map<String, String> headers = values.length == 4
                ? copyHeaders(values[3], false) : new LinkedHashMap<>();
        return new VodSpiderProxyResponse(status, mime, (InputStream) values[2], headers);
    }

    /**
     * NanoHTTPD Response exposes getStatus(), getMimeType(), getData(), and
     * getHeaders(). Status is normally an enum implementing IStatus, whose
     * getRequestStatus() supplies the HTTP integer code.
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
            Object rawHeaders = invokeOptionalNoArg(response, "getHeaders");
            Map<String, String> headers = copyHeaders(rawHeaders, true);
            return new VodSpiderProxyResponse(status, mime, (InputStream) data, headers);
        } catch (IllegalArgumentException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalArgumentException(
                    "Unsupported CatVod proxy response; expected NanoHTTPD.Response accessors",
                    failure);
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

    private static Object invokeOptionalNoArg(Object target, String name) throws Exception {
        try {
            return invokeNoArg(target, name);
        } catch (NoSuchMethodException absent) {
            return null;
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
