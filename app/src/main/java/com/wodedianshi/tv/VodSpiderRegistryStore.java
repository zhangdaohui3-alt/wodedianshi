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

    /** Descriptor plus explicit user-controlled enabled state for the management screen. */
    public static final class Entry {
        public final VodSpiderSiteConfig site;
        public final boolean enabled;

        private Entry(VodSpiderSiteConfig site, boolean enabled) {
            this.site = site;
            this.enabled = enabled;
        }
    }

    private VodSpiderRegistryStore() {}

    /** Returns the number of newly registered descriptors, or -1 on an unsafe read/write. */
    public static int merge(Context context, List<VodSpiderSiteConfig> incoming) {
        if (context == null || incoming == null || incoming.isEmpty()) return 0;
        synchronized (LOCK) {
            try {
                JSONArray rows = readRows(context);
                LinkedHashMap<String, JSONObject> indexed = indexRows(rows);
                if (indexed == null) return -1;
                int added = 0;
                boolean modified = false;
                for (VodSpiderSiteConfig site : incoming) {
                    if (site == null) continue;
                    String identity = identity(site.key, site.api);
                    if (identity.equals("|")) continue;
                    JSONObject previous = indexed.get(identity);
                    if (previous == null) {
                        // Explicit consent is required later; never auto-enable imported remote code.
                        indexed.put(identity, site.toJson(false));
                        added++;
                        modified = true;
                    } else {
                        // Refresh changed JAR/ext/header metadata without silently
                        // revoking the user's enable toggle. A changed JAR gets a
                        // new authorization identity and must be explicitly approved again.
                        boolean enabled = previous.optBoolean("enabled", false);
                        JSONObject refreshed = site.toJson(enabled);
                        if (!previous.toString().equals(refreshed.toString())) {
                            indexed.put(identity, refreshed);
                            modified = true;
                        }
                    }
                }
                if (modified) writeRows(context, indexed);
                return added;
            } catch (Exception failure) {
                return -1;
            }
        }
    }

    /** Returns every valid descriptor, including disabled entries, in stable import order. */
    public static List<Entry> loadAll(Context context) {
        ArrayList<Entry> result = new ArrayList<>();
        if (context == null) return result;
        synchronized (LOCK) {
            try {
                JSONArray rows = readRows(context);
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row == null) continue;
                    try {
                        result.add(new Entry(VodSpiderSiteConfig.parse(row),
                                row.optBoolean("enabled", false)));
                    } catch (RuntimeException invalid) {
                        // One malformed remote descriptor must not hide other saved entries.
                    }
                }
            } catch (Exception ignored) {
                result.clear();
            }
        }
        return result;
    }

    /** Compatibility/runtime view: only explicitly enabled descriptors are returned. */
    public static List<VodSpiderSiteConfig> load(Context context) {
        ArrayList<VodSpiderSiteConfig> result = new ArrayList<>();
        for (Entry entry : loadAll(context)) if (entry.enabled) result.add(entry.site);
        return result;
    }

    /** Changes execution eligibility only after an explicit management-screen user action. */
    public static boolean setEnabled(Context context, String key, String api, boolean enabled) {
        if (context == null) return false;
        synchronized (LOCK) {
            try {
                LinkedHashMap<String, JSONObject> rows = indexRows(readRows(context));
                if (rows == null) return false;
                JSONObject row = rows.get(identity(key, api));
                if (row == null) return false;
                row.put("enabled", enabled);
                writeRows(context, rows);
                return true;
            } catch (Exception failure) {
                return false;
            }
        }
    }

    /** Removes only the exact key+api identity; never broad-matches by display name. */
    public static boolean remove(Context context, String key, String api) {
        if (context == null) return false;
        synchronized (LOCK) {
            try {
                LinkedHashMap<String, JSONObject> rows = indexRows(readRows(context));
                if (rows == null || rows.remove(identity(key, api)) == null) return false;
                writeRows(context, rows);
                return true;
            } catch (Exception failure) {
                return false;
            }
        }
    }

    private static JSONArray readRows(Context context) throws Exception {
        String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                context.getApplicationContext()).appStateDao().getValue(KEY);
        return stored == null ? new JSONArray() : new JSONArray(stored);
    }

    private static LinkedHashMap<String, JSONObject> indexRows(JSONArray rows) throws Exception {
        LinkedHashMap<String, JSONObject> indexed = new LinkedHashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) return null;
            String identity = identity(row.optString("key", ""), row.optString("api", ""));
            if (identity.equals("|") || indexed.containsKey(identity)) return null;
            indexed.put(identity, new JSONObject(row.toString()));
        }
        return indexed;
    }

    private static void writeRows(Context context, LinkedHashMap<String, JSONObject> indexed)
            throws Exception {
        JSONArray next = new JSONArray();
        for (JSONObject row : indexed.values()) next.put(row);
        new com.wodedianshi.tv.db.AppStateEditor(context.getApplicationContext())
                .putString(KEY, next.toString()).apply();
    }

    private static String identity(String key, String api) {
        return (key == null ? "" : key.trim()) + "|" + (api == null ? "" : api.trim());
    }
}
