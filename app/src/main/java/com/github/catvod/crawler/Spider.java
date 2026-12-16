package com.github.catvod.crawler;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;

import com.github.catvod.Proxy;
import com.github.catvod.net.Net;
import com.github.catvod.utils.Js;
import com.github.catvod.utils.Local;

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.json.JSONObject;

/**
 * Clean-room CatVod Java Spider ABI subset, implemented from the published
 * integration contract. This is a host compatibility surface, not copied SDK
 * implementation code; individual Spider JARs remain separately supplied.
 */
public abstract class Spider implements AutoCloseable {
    public String siteKey;
    public Net net;
    public Local local;
    public final Js js = new Js();

    public void init(Context context) throws Exception {}

    public void init(Context context, String extend) throws Exception {
        init(context);
    }

    public String homeContent(boolean filter) throws Exception {
        return "{\"class\":[]}";
    }

    public String homeVideoContent() throws Exception {
        return "{\"list\":[]}";
    }

    public String categoryContent(String tid, String page, boolean filter,
                                  HashMap<String, String> extend) throws Exception {
        return "{\"list\":[]}";
    }

    public String detailContent(List<String> ids) throws Exception {
        return "{\"list\":[]}";
    }

    public String searchContent(String key, boolean quick) throws Exception {
        return searchContent(key, quick, "1");
    }

    public String searchContent(String key, boolean quick, String page) throws Exception {
        return "{\"list\":[]}";
    }

    public String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        return "{}";
    }

    public String liveContent(String url) throws Exception {
        return "";
    }

    /** Optional live danmaku subscription; the host closes it on channel change or shutdown. */
    public AutoCloseable danmaku(String id, Consumer<JSONObject> emit) throws Exception {
        return null;
    }

    public boolean manualVideoCheck() throws Exception { return false; }
    public boolean isVideoFormat(String url) throws Exception { return false; }

    public Object[] proxy(Map<String, String> params) throws Exception {
        return new Object[]{404, "text/plain; charset=utf-8",
                new ByteArrayInputStream(new byte[0])};
    }

    public String action(String action) throws Exception { return "{}"; }

    public String proxyUrl() {
        return proxyUrl(Collections.emptyMap());
    }

    public String proxyUrl(Map<String, String> params) {
        return proxyUrl(params, true);
    }

    public String proxyUrl(Map<String, String> params, boolean localOnly) {
        if (siteKey == null || siteKey.trim().isEmpty())
            throw new IllegalStateException("Spider siteKey is not initialized");
        Uri.Builder builder = Uri.parse(Proxy.getUrl(siteKey, localOnly)).buildUpon();
        builder.appendQueryParameter("do", "jar");
        builder.appendQueryParameter("siteKey", siteKey);
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                String key = entry.getKey();
                if (key == null || entry.getValue() == null)
                    throw new IllegalArgumentException("Spider proxy parameters must be strings");
                if ("do".equals(key) || "siteKey".equals(key))
                    throw new IllegalArgumentException("do/siteKey are reserved proxy parameters");
                builder.appendQueryParameter(key, entry.getValue());
            }
        }
        return builder.build().toString();
    }

    public Activity getActivity() { return com.github.catvod.Runtime.activity(); }

    public String danmakuUrl(String id) {
        if (siteKey == null || siteKey.isEmpty() || id == null || id.isEmpty())
            throw new IllegalArgumentException("Danmaku requires siteKey and ID");
        return new Uri.Builder().scheme("spider").authority(siteKey).appendPath(id).build().toString();
    }

    public void destroy() {}

    @Override public void close() {
        try { js.close(); } finally { if (net != null) net.close(); }
    }
}
