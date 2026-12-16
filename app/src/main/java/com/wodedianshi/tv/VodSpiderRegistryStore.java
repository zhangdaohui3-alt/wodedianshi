package com.wodedianshi.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Separate persistent registry for non-executable TVBox Spider descriptors.
 * Imported entries are always disabled; this store never downloads or executes code.
 */
public final class VodSpiderRegistryStore {
    private static final String KEY = "vod_spider_registry_v1";
    private static final Object LOCK = new Object();

    private VodSpiderRegistryStore() {}

    /** Returns the number of newly registered descriptors, or -1 on an unsafe read/write. */
    public static int merge(Context context, List<VodSpiderSiteConfig> incoming) {
        if (context == null || incoming == null || incoming.isEmpty()) return 0;
        synchronized (LOCK) {
            try {
                Context app = context.getApplicationContext();
                String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(app)
                        .appStateDao().getValue(KEY);
                JSONArray previous = stored == null ? new JSONArray() : new JSONArray(stored);
                LinkedHashMap<String,JSONObject> rows = new LinkedHashMap<>();
                for (int i = 0; i < previous.length(); i++) {
                    JSONObject row = previous.optJSONObject(i);
                    if (row == null) return -1;
                    String identity = identity(row.optString("key", ""), row.optString("api", ""));
                    if (identity.equals("|")) return -1;
                    rows.put(identity, new JSONObject(row.toString()));
                }
                int added = 0;
                for (VodSpiderSiteConfig site : incoming) {
                    if (site == null) continue;
                    String identity = identity(site.key, site.api);
                    if (rows.containsKey(identity)) continue;
                    // Explicit consent is required later; never auto-enable imported remote code.
                    rows.put(identity, site.toJson(false));
                    added++;
                }
                JSONArray next = new JSONArray();
                for (JSONObject row : rows.values()) next.put(row);
                new com.wodedianshi.tv.db.AppStateEditor(app).putString(KEY, next.toString()).apply();
                return added;
            } catch (Exception failure) {
                return -1;
            }
        }
    }

    /** Returns a defensive snapshot; malformed persistence fails closed as an empty list. */
    public static List<VodSpiderSiteConfig> load(Context context) {
        ArrayList<VodSpiderSiteConfig> result = new ArrayList<>();
        if (context == null) return result;
        synchronized (LOCK) {
            try {
                String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                        context.getApplicationContext()).appStateDao().getValue(KEY);
                JSONArray rows = stored == null ? new JSONArray() : new JSONArray(stored);
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row == null || !row.optBoolean("enabled", false)) continue;
                    result.add(VodSpiderSiteConfig.parse(row));
                }
            } catch (Exception ignored) {
                result.clear();
            }
        }
        return result;
    }

    private static String identity(String key, String api) {
        return (key == null ? "" : key.trim()) + "|" + (api == null ? "" : api.trim());
    }
}
