package com.wodedianshi.tv.yingshicang;

import android.content.Context;

import com.wodedianshi.tv.db.AppStateEditor;
import com.wodedianshi.tv.db.RoomDatabaseProvider;

import java.util.function.Function;

/**
 * YingShiCang CatalogStore persistence adapter.
 *
 * The catalog book and its nested-store semantics are transplanted unchanged;
 * only the original Prefers/EventBus boundary is connected to MyTV's existing
 * Room-backed application state. VOD catalogs use their own key and do not
 * touch live or ordinary VOD source registries.
 */
public final class CatalogStore {
    private static final String PREFIX = "yingshicang_vod_catalog_v1:";

    private CatalogStore() {}

    private static String key(String subscription) {
        if (subscription == null || subscription.trim().isEmpty())
            throw new IllegalArgumentException("empty catalog address");
        return PREFIX + subscription.trim();
    }

    public static CatalogBook read(Context context, String subscription) {
        if (context == null) return CatalogBook.empty();
        try {
            String raw = RoomDatabaseProvider.get(context.getApplicationContext())
                    .appStateDao().getValue(key(subscription));
            return CatalogBook.from(raw);
        } catch (Exception ignored) {
            return CatalogBook.empty();
        }
    }

    public static <T> T edit(Context context, String subscription,
                             Function<CatalogBook, T> change) {
        if (context == null || change == null)
            throw new IllegalArgumentException("context/change is null");
        Context app = context.getApplicationContext();
        synchronized (CatalogStore.class) {
            CatalogBook current = read(app, subscription);
            T result = change.apply(current);
            new AppStateEditor(app).putString(key(subscription), current.toJson()).apply();
            return result;
        }
    }

    /** Save the completed catalog expansion produced by the imported upstream loader. */
    public static boolean save(Context context, String subscription, CatalogBook book) {
        if (context == null || book == null) return false;
        try {
            Context app = context.getApplicationContext();
            synchronized (CatalogStore.class) {
                new AppStateEditor(app).putString(key(subscription), book.toJson()).apply();
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean remove(Context context, String subscription) {
        if (context == null) return false;
        try {
            Context app = context.getApplicationContext();
            synchronized (CatalogStore.class) {
                new AppStateEditor(app).remove(key(subscription)).apply();
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
