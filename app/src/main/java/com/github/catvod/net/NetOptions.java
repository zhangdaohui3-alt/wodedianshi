package com.github.catvod.net;

import org.json.JSONObject;

/** Parsed options for the clean-room CatVod Java network compatibility layer. */
public final class NetOptions {
    public final int timeoutMs;
    public final int callTimeoutMs;
    public final String method;
    public final String body;
    public final JSONObject headers;
    public final boolean useCookies;

    private NetOptions(int timeoutMs, int callTimeoutMs, String method,
                       String body, JSONObject headers, boolean useCookies) {
        this.timeoutMs = timeoutMs;
        this.callTimeoutMs = callTimeoutMs;
        this.method = method;
        this.body = body;
        this.headers = headers;
        this.useCookies = useCookies;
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
        JSONObject headers = value.optJSONObject("headers");
        return new NetOptions(timeout, callTimeout, method, body,
                headers == null ? new JSONObject() : headers, value.optBoolean("cookie", false));
    }

    public static NetOptions defaults() { return from("{}"); }
}
