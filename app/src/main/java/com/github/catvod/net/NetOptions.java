package com.github.catvod.net;

import org.json.JSONObject;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/** Parsed options for the clean-room CatVod Java network compatibility layer. */
public class NetOptions {
    public final int timeoutMs;
    public final int callTimeoutMs;
    public final String method;
    public final String body;
    public final JSONObject headers;
    public final boolean useCookies;
    private final int buffer;
    private final int redirect;
    private final String postType;
    private final JsonElement data;
    private final JsonElement rawBody;
    private final JsonElement params;
    private final int ping;
    private final int idle;
    private final boolean reconnect;
    private final long maxBytes;
    private final long size;
    private final int threads;

    public NetOptions() { this(15000, 15000, "GET", null, new JSONObject(), false, 0, 1, "json", null, null, null, 0, 0, false, Long.MAX_VALUE, -1L, 0); }

    private NetOptions(int timeoutMs, int callTimeoutMs, String method,
                       String body, JSONObject headers, boolean useCookies,
                       int buffer, int redirect, String postType, JsonElement data, JsonElement rawBody, JsonElement params,
                       int ping, int idle, boolean reconnect, long maxBytes, long size, int threads) {
        this.timeoutMs = timeoutMs;
        this.callTimeoutMs = callTimeoutMs;
        this.method = method;
        this.body = body;
        this.headers = headers;
        this.useCookies = useCookies;
        this.buffer = buffer;
        this.redirect = redirect;
        this.postType = postType;
        this.data = data;
        this.rawBody = rawBody;
        this.params = params;
        this.ping = ping;
        this.idle = idle;
        this.reconnect = reconnect;
        this.maxBytes = maxBytes;
        this.size = size;
        this.threads = threads;
    }

    public static NetOptions from(String json) {
        JSONObject value;
        try { value = json == null || json.trim().isEmpty() ? new JSONObject() : new JSONObject(json); }
        catch (Exception invalid) { throw new IllegalArgumentException("Invalid NetOptions JSON", invalid); }
        int timeout = Math.max(0, value.optInt("timeout", 15000));
        int callTimeout = Math.max(0, value.optInt("callTimeout", timeout));
        String method = value.optString("method", "GET").trim().toUpperCase(java.util.Locale.ROOT);
        if (!method.matches("[A-Z]{3,10}")) throw new IllegalArgumentException("Invalid HTTP method");
        Object rawBody = value.opt("body");
        String body = rawBody == null || rawBody == JSONObject.NULL ? null : String.valueOf(rawBody);
        JSONObject headers = parseHeaders(value.opt("headers"));
        int buffer = value.optInt("buffer", 0);
        if (buffer < 0 || buffer > 3) throw new IllegalArgumentException("buffer must be 0..3");
        int redirect = value.optInt("redirect", 1);
        if (redirect != 0 && redirect != 1) throw new IllegalArgumentException("redirect must be 0 or 1");
        String postType = value.optString("postType", "json");
        if (!"json".equalsIgnoreCase(postType) && !"form".equalsIgnoreCase(postType)
                && !"form-data".equalsIgnoreCase(postType) && !"text".equalsIgnoreCase(postType))
            throw new IllegalArgumentException("unsupported postType");
        JsonElement data = asJsonElement(value.opt("data"));
        JsonElement rawBodyElement = asJsonElement(rawBody);
        // CatVod request options may carry both legacy body text and structured data.
        // Keep both fields; bodyBytes/message prefer structured data only when a caller selects it.
        if (rawBodyElement != null && rawBodyElement.isJsonArray()
                && !hasContentType(headers))
            throw new IllegalArgumentException("Raw byte body requires Content-Type");
        return new NetOptions(timeout, callTimeout, method, body,
                headers, value.optBoolean("cookie", false),
                buffer, redirect, postType, data, rawBodyElement,
                asJsonElement(value.opt("params")), Math.max(0, value.optInt("ping", 0)),
                Math.max(0, value.optInt("idle", 0)), value.optBoolean("reconnect", false),
                value.has("maxBytes") ? value.optLong("maxBytes", Long.MAX_VALUE) : Long.MAX_VALUE,
                value.has("size") ? value.optLong("size", -1L) : -1L,
                Math.max(0, Math.min(4, value.optInt("threads", 0))));
    }

    private static JSONObject parseHeaders(Object raw) {
        if (raw == null || raw == JSONObject.NULL) return new JSONObject();
        if (raw instanceof JSONObject) return (JSONObject) raw;
        if (raw instanceof String) {
            try { return new JSONObject((String) raw); }
            catch (Exception invalid) { throw new IllegalArgumentException("headers must be a JSON object", invalid); }
        }
        throw new IllegalArgumentException("headers must be a JSON object");
    }

    private static JsonElement asJsonElement(Object value) {
        if (value == null || value == JSONObject.NULL) return null;
        if (value instanceof JSONObject || value instanceof org.json.JSONArray)
            return JsonParser.parseString(value.toString());
        if (value instanceof String) return new JsonPrimitive((String) value);
        if (value instanceof Number) return new JsonPrimitive((Number) value);
        if (value instanceof Boolean) return new JsonPrimitive((Boolean) value);
        return JsonParser.parseString(String.valueOf(value));
    }

    public static NetOptions defaults() { return from("{}"); }
    public long getMaxBytes() { if (maxBytes <= 0) throw new IllegalArgumentException("Invalid download size limit"); return maxBytes; }
    public long getSize() { if (size == 0 || size < -1) throw new IllegalArgumentException("Invalid download size"); return size; }
    public int getThreads() { return threads; }
    public int getPing() { return ping; }
    public int getIdle() { return idle; }
    public boolean isReconnect() { return reconnect; }

    public int getBuffer() { return buffer; }
    public int getRedirect() { return redirect; }
    public boolean isRedirect() { return redirect == 1; }
    public int getTimeout() { return timeoutMs; }
    public int getCallTimeout() { return callTimeoutMs; }
    public String getPostType() { return postType; }
    public String getMethod() { return method.toLowerCase(java.util.Locale.ROOT); }
    public String getBody() { return body; }
    public boolean isCookie() { return useCookies; }
    public JsonElement getData() { return data; }
    public JsonElement getParams() { return params; }

    private static boolean hasContentType(JSONObject headers) {
        for (java.util.Iterator<String> keys = headers.keys(); keys.hasNext();) {
            if ("content-type".equalsIgnoreCase(keys.next())) return true;
        }
        return false;
    }

    boolean isMultipart() { return "form-data".equalsIgnoreCase(postType); }

    String contentType(String boundary) {
        if (isMultipart()) return "multipart/form-data; boundary=" + boundary;
        if ("form".equalsIgnoreCase(postType)) return "application/x-www-form-urlencoded; charset=utf-8";
        if ("text".equalsIgnoreCase(postType)) return "text/plain; charset=utf-8";
        return "application/json; charset=utf-8";
    }

    byte[] bodyBytes(String boundary) {
        if (data != null) {
            if (isMultipart()) return multipartBytes(data, boundary);
            return message().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        if (rawBody == null) return body == null ? null : body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (rawBody.isJsonPrimitive() && rawBody.getAsJsonPrimitive().isString())
            return rawBody.getAsString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (!rawBody.isJsonArray()) throw new IllegalArgumentException("Raw body must be text or bytes");
        com.google.gson.JsonArray values = rawBody.getAsJsonArray();
        byte[] result = new byte[values.size()];
        for (int i = 0; i < values.size(); i++) {
            JsonElement item = values.get(i);
            if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber())
                throw new IllegalArgumentException("Raw body bytes must be integers from 0 to 255");
            int value;
            try {
                value = item.getAsBigDecimal().intValueExact();
            } catch (ArithmeticException | NumberFormatException invalid) {
                throw new IllegalArgumentException("Raw body bytes must be integers from 0 to 255", invalid);
            }
            if (value < 0 || value > 255) throw new IllegalArgumentException("Raw body bytes must be integers from 0 to 255");
            result[i] = (byte) value;
        }
        return result;
    }

    private static byte[] multipartBytes(JsonElement data, String boundary) {
        if (boundary == null || boundary.isEmpty() || !data.isJsonObject())
            throw new IllegalArgumentException("form-data requires an object and a multipart boundary");
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        for (java.util.Map.Entry<String, JsonElement> entry : data.getAsJsonObject().entrySet()) {
            JsonElement raw = entry.getValue();
            if (raw != null && raw.isJsonArray()) {
                for (JsonElement value : raw.getAsJsonArray()) writePart(output, boundary, entry.getKey(), value);
            } else {
                writePart(output, boundary, entry.getKey(), raw);
            }
        }
        writeUtf8(output, "--" + boundary + "--\r\n");
        return output.toByteArray();
    }

    private static void writePart(java.io.ByteArrayOutputStream output, String boundary,
                                  String name, JsonElement raw) {
        String safeName = name.replace("\\", "_").replace("\"", "_").replace("\r", "").replace("\n", "");
        String value = raw == null || raw.isJsonNull() ? ""
                : raw.isJsonPrimitive() ? raw.getAsString() : raw.toString();
        writeUtf8(output, "--" + boundary + "\r\n");
        writeUtf8(output, "Content-Disposition: form-data; name=\"" + safeName + "\"\r\n\r\n");
        writeUtf8(output, value + "\r\n");
    }

    private static void writeUtf8(java.io.ByteArrayOutputStream output, String value) {
        try { output.write(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
        catch (java.io.IOException impossible) { throw new IllegalStateException(impossible); }
    }

    String message() {
        if (data == null) return body;
        if (data.isJsonPrimitive() && data.getAsJsonPrimitive().isString()) return data.getAsString();
        if ("form".equalsIgnoreCase(postType) && data.isJsonObject()) {
            StringBuilder encoded = new StringBuilder();
            for (java.util.Map.Entry<String, JsonElement> entry : data.getAsJsonObject().entrySet()) {
                JsonElement value = entry.getValue();
                if (value != null && value.isJsonArray()) {
                    for (JsonElement item : value.getAsJsonArray()) appendFormValue(encoded, entry.getKey(), item);
                } else {
                    appendFormValue(encoded, entry.getKey(), value);
                }
            }
            return encoded.toString();
        }
        return data.toString();
    }

    private static void appendFormValue(StringBuilder output, String key, JsonElement value) {
        if (output.length() > 0) output.append('&');
        try {
            output.append(java.net.URLEncoder.encode(key, "UTF-8"));
            output.append('=');
            output.append(java.net.URLEncoder.encode(value == null || value.isJsonNull()
                    ? "" : value.isJsonPrimitive() ? value.getAsString() : value.toString(), "UTF-8"));
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
    public java.util.Map<String,String> getHeader() {
        java.util.LinkedHashMap<String,String> result = new java.util.LinkedHashMap<>();
        for (java.util.Iterator<String> keys=headers.keys();keys.hasNext();) {
            String key=keys.next(); Object value=headers.opt(key);
            if(value!=null&&value!=JSONObject.NULL)result.put(key,String.valueOf(value));
        }
        return java.util.Collections.unmodifiableMap(result);
    }
    public String getCharset() {
        for(java.util.Map.Entry<String,String> entry:getHeader().entrySet()) {
            if(!"content-type".equalsIgnoreCase(entry.getKey()))continue;
            for(String part:entry.getValue().split(";")) {
                String value=part.trim();
                if(value.toLowerCase(java.util.Locale.ROOT).startsWith("charset="))
                    return value.substring(8).replace("\\\"","").trim();
            }
        }
        return "UTF-8";
    }
}
