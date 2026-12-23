package com.wodedianshi.tv.yingshicang;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * YingShiCang CatalogFetch port.
 *
 * The upstream Decoder/UrlUtil transport is supplied by MyTV's existing bounded
 * HTTP fetcher. Parsing, refusal handling, nested-store state updates and the
 * user-safe error text follow the upstream catalog fetch contract.
 */
public final class CatalogFetch {
    public static final String TAG = "Catalog";
    public static final long TIMEOUT_MS = 10_000L;

    public interface Fetcher {
        String get(String url) throws Exception;
    }

    private CatalogFetch() {}

    public static Catalog.Listing read(String url, Fetcher fetcher) throws Exception {
        if (fetcher == null) throw new IllegalArgumentException("配置读取器不可用");
        return parse(url, fetcher.get(url));
    }

    public static Catalog.Listing parse(String url, String json) {
        JsonElement element;
        try {
            element = JsonParser.parseString(json == null ? "" : json);
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("不是有效的配置", error);
        }
        if (element == null || !element.isJsonObject())
            throw new IllegalArgumentException("不是有效的配置");
        JsonObject object = element.getAsJsonObject();
        if (object.has("msg")) {
            JsonElement message = object.get("msg");
            throw new IllegalArgumentException(message != null && message.isJsonPrimitive()
                    ? message.getAsString() : "地址拒绝了请求");
        }
        return Catalog.read(url, object);
    }

    /** Read a store and persist its lines/stores/failure into the imported catalog book. */
    public static String readStore(android.content.Context context, String subscription,
                                   String store, Fetcher fetcher) {
        Catalog.Listing listing = null;
        String error = null;
        try {
            listing = read(store, fetcher);
        } catch (Exception failure) {
            if (Thread.currentThread().isInterrupted()) return null;
            error = message(failure);
        }
        Catalog.Listing result = listing;
        String failure = error;
        CatalogStore.edit(context, subscription, book -> {
            book.read(subscription, store, result, failure);
            return null;
        });
        return error;
    }

    public static String message(Throwable error) {
        String value = error == null ? null : error.getMessage();
        if (value == null || value.isEmpty()) return "连接失败";
        value = value.replaceAll("https?://\\\\S+", "").trim();
        return value.length() > 80 ? value.substring(0, 80) : value;
    }
}
