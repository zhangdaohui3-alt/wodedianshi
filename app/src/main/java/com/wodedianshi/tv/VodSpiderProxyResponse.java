package com.wodedianshi.tv;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Validated CatVod Java proxy response.
 *
 * CatVod's Java contract is [status, mime, InputStream, optional headers].
 * The stream remains owned by the playback proxy and must be closed when the
 * downstream player finishes or cancels the request.
 */
public final class VodSpiderProxyResponse implements Closeable {
    private final int statusCode;
    private final String contentType;
    private final InputStream body;
    private final Map<String, String> headers;
    private boolean closed;

    private VodSpiderProxyResponse(int statusCode, String contentType,
                                   InputStream body, Map<String, String> headers) {
        this.statusCode = statusCode;
        this.contentType = contentType;
        this.body = body;
        this.headers = Collections.unmodifiableMap(headers);
    }

    public static VodSpiderProxyResponse from(Object raw) {
        if (!(raw instanceof Object[])) {
            throw new IllegalArgumentException(
                    "CatVod Java proxy must return [status, mime, InputStream, headers?]");
        }
        Object[] values = (Object[]) raw;
        if (values.length < 3 || values.length > 4) {
            throw new IllegalArgumentException("CatVod proxy response must contain 3 or 4 fields");
        }
        if (!(values[0] instanceof Number)) {
            throw new IllegalArgumentException("CatVod proxy status must be numeric");
        }
        int status = ((Number) values[0]).intValue();
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("CatVod proxy status is outside HTTP range");
        }
        if (!(values[1] instanceof String) || ((String) values[1]).trim().isEmpty()) {
            throw new IllegalArgumentException("CatVod proxy MIME type is required");
        }
        if (!(values[2] instanceof InputStream)) {
            throw new IllegalArgumentException("CatVod Java proxy body must be an InputStream");
        }

        Map<String, String> headers = new LinkedHashMap<>();
        if (values.length == 4 && values[3] != null) {
            if (!(values[3] instanceof Map)) {
                throw new IllegalArgumentException("CatVod proxy headers must be a Map");
            }
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) values[3]).entrySet()) {
                if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String)) {
                    throw new IllegalArgumentException("CatVod proxy header names and values must be strings");
                }
                String name = ((String) entry.getKey()).trim();
                if (name.isEmpty()) {
                    throw new IllegalArgumentException("CatVod proxy header name cannot be empty");
                }
                headers.put(name, (String) entry.getValue());
            }
        }
        return new VodSpiderProxyResponse(status, ((String) values[1]).trim(),
                (InputStream) values[2], headers);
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
