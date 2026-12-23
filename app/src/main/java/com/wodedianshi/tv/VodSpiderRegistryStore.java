package com.wodedianshi.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.TreeMap;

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
                    if (site.key == null || site.key.trim().isEmpty()
                            || site.api == null || site.api.trim().isEmpty()) continue;
                    String identity = identity(site);
                    if (identity.isEmpty()) continue;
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
        sortByPlaybackHealth(context, result);
        return result;
    }

    /**
     * Keep Spider repositories in proven playback order. API catalogue health and
     * actual playback-output health are independent circuits, just like CMS/T4.
     * Never discard an enabled provider: unhealthy entries remain available as fallbacks.
     */
    static void sortByPlaybackHealth(Context context, List<VodSpiderSiteConfig> sites) {
        if (context == null || sites == null || sites.size() < 2) return;
        final java.util.HashMap<String, VodSourceHealthPolicy.Snapshot> api = new java.util.HashMap<>();
        final java.util.HashMap<String, VodSourceHealthPolicy.Snapshot> output = new java.util.HashMap<>();
        for (VodSpiderSiteConfig site : sites) {
            if (site == null || site.key == null || site.key.trim().isEmpty()) continue;
            String sourceId = "spider:" + site.key.trim();
            api.put(sourceId, VodSourceRegistryStore.loadHealth(context, sourceId));
            output.put(sourceId, VodSourceRegistryStore.loadHealth(context, sourceId,
                    VodSourceRegistryStore.HealthDimension.PLAYBACK_OUTPUT));
        }
        java.util.Collections.sort(sites, (left, right) -> {
            String leftId = left == null || left.key == null ? "" : "spider:" + left.key.trim();
            String rightId = right == null || right.key == null ? "" : "spider:" + right.key.trim();
            VodSourceHealthPolicy.Snapshot leftApi = api.get(leftId);
            VodSourceHealthPolicy.Snapshot rightApi = api.get(rightId);
            int compare = Integer.compare(healthRank(leftApi), healthRank(rightApi));
            if (compare != 0) return compare;
            compare = Integer.compare(healthRank(output.get(leftId)), healthRank(output.get(rightId)));
            if (compare != 0) return compare;
            long leftSuccess = Math.max(leftApi == null ? 0L : leftApi.lastSuccessAtMs,
                    output.containsKey(leftId) ? output.get(leftId).lastSuccessAtMs : 0L);
            long rightSuccess = Math.max(rightApi == null ? 0L : rightApi.lastSuccessAtMs,
                    output.containsKey(rightId) ? output.get(rightId).lastSuccessAtMs : 0L);
            return Long.compare(rightSuccess, leftSuccess);
        });
    }

    private static int healthRank(VodSourceHealthPolicy.Snapshot snapshot) {
        if (snapshot == null || (snapshot.lastSuccessAtMs == 0L && snapshot.lastFailureAtMs == 0L)) return 1;
        if (snapshot.state == VodSourceHealthPolicy.State.HEALTHY) return 0;
        if (snapshot.state == VodSourceHealthPolicy.State.DEGRADED) return 1;
        return 2;
    }

    /** Changes execution eligibility only after an explicit management-screen user action. */
    public static boolean setEnabled(Context context, String key, String api, boolean enabled) {
        return setEnabled(context, key, api, null, enabled);
    }

    /** Exact full-descriptor toggle; distinguishes same key/API/JAR with different ext or headers. */
    public static boolean setEnabled(Context context, VodSpiderSiteConfig site, boolean enabled) {
        if (context == null || site == null) return false;
        synchronized (LOCK) {
            try {
                LinkedHashMap<String, JSONObject> rows = indexRows(readRows(context));
                if (rows == null) return false;
                JSONObject row = rows.get(identity(site));
                if (row == null) return false;
                row.put("enabled", enabled);
                writeRows(context, rows);
                return true;
            } catch (Exception failure) { return false; }
        }
    }

    /** JAR is part of the authorization identity: same key/API with another JAR is distinct. */
    public static boolean setEnabled(Context context, String key, String api, String jar, boolean enabled) {
        if (context == null) return false;
        synchronized (LOCK) {
            try {
                LinkedHashMap<String, JSONObject> rows = indexRows(readRows(context));
                if (rows == null) return false;
                String target = findIdentity(rows, key, api, jar);
                JSONObject row = target == null ? null : rows.get(target);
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
        return remove(context, key, api, null);
    }

    /** Remove one exact Spider authorization identity without touching sibling repositories. */
    public static boolean remove(Context context, VodSpiderSiteConfig site) {
        if (context == null || site == null) return false;
        synchronized (LOCK) {
            try {
                LinkedHashMap<String, JSONObject> rows = indexRows(readRows(context));
                if (rows == null || rows.remove(identity(site)) == null) return false;
                writeRows(context, rows);
                return true;
            } catch (Exception failure) { return false; }
        }
    }

    public static boolean remove(Context context, String key, String api, String jar) {
        if (context == null) return false;
        synchronized (LOCK) {
            try {
                LinkedHashMap<String, JSONObject> rows = indexRows(readRows(context));
                if (rows == null) return false;
                String target = findIdentity(rows, key, api, jar);
                if (target == null || rows.remove(target) == null) return false;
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
            VodSpiderSiteConfig site;
            try { site = VodSpiderSiteConfig.parse(row); }
            catch (RuntimeException invalid) { return null; }
            String identity = identity(site);
            if (identity.isEmpty() || indexed.containsKey(identity)) return null;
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

    /** Legacy triple retained only for reading 7.47 and earlier item identifiers. */
    static String identity(String key, String api, String jar) {
        return (key == null ? "" : key.trim()) + "|" + (api == null ? "" : api.trim())
                + "|" + (jar == null ? "" : jar.trim());
    }

    /**
     * Full execution identity. ext, headers, parser endpoints, rules and runtime
     * switches can change what a Spider returns even when key/API/JAR are equal.
     * Display name and enabled consent are deliberately excluded.
     */
    static String identity(VodSpiderSiteConfig site) {
        if (site == null) return "";
        try {
            JSONObject descriptor = site.toJson(false);
            descriptor.remove("name");
            descriptor.remove("enabled");
            Object canonical = canonicalize(descriptor);
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(String.valueOf(canonical).getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder("v2:");
            for (byte value : digest) out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return out.toString();
        } catch (Exception invalid) { return ""; }
    }

    /** Recursively sort object keys while preserving array order for stable config hashes. */
    private static Object canonicalize(Object value) throws Exception {
        if (value instanceof JSONObject) {
            JSONObject source = (JSONObject) value;
            JSONArray names = source.names();
            TreeMap<String, Object> sorted = new TreeMap<>();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String name = names.optString(i, "");
                    sorted.put(name, canonicalize(source.get(name)));
                }
            }
            JSONObject result = new JSONObject();
            for (Map.Entry<String, Object> entry : sorted.entrySet())
                result.put(entry.getKey(), entry.getValue());
            return result;
        }
        if (value instanceof JSONArray) {
            JSONArray source = (JSONArray) value;
            JSONArray result = new JSONArray();
            for (int i = 0; i < source.length(); i++)
                result.put(canonicalize(source.get(i)));
            return result;
        }
        return value;
    }

    /** True for the new full identity and legacy 7.47 depot records. */
    static boolean matchesIdentity(VodSpiderSiteConfig site, String storedIdentity) {
        if (site == null || storedIdentity == null) return false;
        return identity(site).equals(storedIdentity)
                || identity(site.key, site.api, site.jar).equals(storedIdentity);
    }

    /** Legacy key/API/JAR calls resolve only when exactly one full descriptor matches. */
    private static String findIdentity(LinkedHashMap<String, JSONObject> rows,
                                       String key, String api, String jar) {
        String wantedKey = key == null ? "" : key.trim();
        String wantedApi = api == null ? "" : api.trim();
        String wantedJar = jar == null ? "" : jar.trim();
        String match = null;
        for (Map.Entry<String, JSONObject> entry : rows.entrySet()) {
            JSONObject row = entry.getValue();
            if (!wantedKey.equals(row.optString("key", "").trim())
                    || !wantedApi.equals(row.optString("api", "").trim())) continue;
            if (!wantedJar.isEmpty() && !wantedJar.equals(row.optString("jar", "").trim())) continue;
            if (match != null) return null;
            match = entry.getKey();
        }
        return match;
    }
}
