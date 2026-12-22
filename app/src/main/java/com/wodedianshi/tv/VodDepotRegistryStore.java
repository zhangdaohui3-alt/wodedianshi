package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * One imported TVBox/FongMi depot (the top-level config URL), kept separately
 * from the child CMS and Spider site registries.
 *
 * This is metadata only: importing a depot never executes remote code.
 */
public final class VodDepotRegistryStore {
    private static final String KEY = "vod_depot_registry_v1";
    private static final Object LOCK = new Object();

    public static final class Depot {
        public final String id;
        public final String name;
        public final String url;
        public final boolean enabled;
        public final int cmsSiteCount;
        public final int spiderSiteCount;
        public final long importedAtMs;

        public Depot(String id, String name, String url, boolean enabled,
                     int cmsSiteCount, int spiderSiteCount, long importedAtMs) {
            this.id = clean(id);
            this.name = clean(name);
            this.url = clean(url);
            this.enabled = enabled;
            this.cmsSiteCount = Math.max(0, cmsSiteCount);
            this.spiderSiteCount = Math.max(0, spiderSiteCount);
            this.importedAtMs = Math.max(0L, importedAtMs);
        }

        public Depot withEnabled(boolean value) {
            return new Depot(id, name, url, value, cmsSiteCount, spiderSiteCount, importedAtMs);
        }

        public Depot withImportStats(String displayName, int cmsCount, int spiderCount, long atMs) {
            return new Depot(id, clean(displayName).isEmpty() ? name : displayName, url,
                    enabled, cmsCount, spiderCount, atMs);
        }
    }

    public static final class Snapshot {
        public final boolean readable;
        public final List<Depot> depots;
        Snapshot(boolean readable, List<Depot> depots) {
            this.readable = readable;
            this.depots = Collections.unmodifiableList(new ArrayList<>(depots));
        }
    }

    private VodDepotRegistryStore() {}

    public static String stableId(String rawUrl) {
        String normalized = normalizeUrl(rawUrl);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder("depot:");
            for (int i = 0; i < 12; i++) out.append(String.format(Locale.ROOT, "%02x", digest[i]));
            return out.toString();
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static String normalizeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty())
            throw new IllegalArgumentException("empty depot URL");
        URI uri = URI.create(rawUrl.trim()).normalize();
        String scheme = uri.getScheme();
        if (uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)))
            throw new IllegalArgumentException("depot URL must be public HTTP(S)");
        return uri.toASCIIString();
    }

    /** Decode strictly: corrupt rows must never be mistaken for an empty depot list. */
    static Snapshot decode(String stored) {
        LinkedHashMap<String, Depot> unique = new LinkedHashMap<>();
        try {
            JSONArray rows = stored == null ? new JSONArray() : new JSONArray(stored);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) return unreadable();
                String url = normalizeUrl(row.optString("url", ""));
                String id = stableId(url);
                String suppliedId = row.optString("id", id);
                if (!id.equals(suppliedId)) return unreadable();
                String name = clean(row.optString("name", ""));
                if (name.isEmpty()) name = url;
                Depot depot = new Depot(id, name, url, row.optBoolean("enabled", true),
                        row.optInt("cmsSiteCount", 0), row.optInt("spiderSiteCount", 0),
                        row.optLong("importedAtMs", 0L));
                if (unique.put(id, depot) != null) return unreadable();
            }
            return new Snapshot(true, new ArrayList<>(unique.values()));
        } catch (Exception invalid) {
            return unreadable();
        }
    }

    private static Snapshot unreadable() {
        return new Snapshot(false, Collections.emptyList());
    }

    static Snapshot merge(Snapshot current, Depot incoming) {
        if (current == null || !current.readable || incoming == null) return unreadable();
        LinkedHashMap<String, Depot> merged = new LinkedHashMap<>();
        for (Depot depot : current.depots) merged.put(depot.id, depot);
        Depot existing = merged.get(incoming.id);
        if (existing != null) {
            merged.put(incoming.id, new Depot(incoming.id,
                    incoming.name.isEmpty() ? existing.name : incoming.name,
                    incoming.url, existing.enabled, incoming.cmsSiteCount,
                    incoming.spiderSiteCount, incoming.importedAtMs));
        } else {
            merged.put(incoming.id, incoming);
        }
        return new Snapshot(true, new ArrayList<>(merged.values()));
    }

    /** Persist a successfully expanded depot; a failed import must not be recorded as success. */
    public static boolean recordImport(android.content.Context context, String name, String url,
                                       int cmsSiteCount, int spiderSiteCount, long importedAtMs) {
        if (context == null) return false;
        try {
            String normalized = normalizeUrl(url);
            Depot incoming = new Depot(stableId(normalized),
                    clean(name).isEmpty() ? normalized : clean(name), normalized, true,
                    cmsSiteCount, spiderSiteCount, importedAtMs);
            synchronized (LOCK) {
                Snapshot current = read(context);
                Snapshot next = merge(current, incoming);
                if (!next.readable) return false;
                return write(context, next.depots);
            }
        } catch (Exception invalid) {
            return false;
        }
    }

    public static Snapshot read(android.content.Context context) {
        if (context == null) return unreadable();
        try {
            String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(KEY);
            return decode(stored);
        } catch (Exception failure) {
            return unreadable();
        }
    }

    public static List<Depot> load(android.content.Context context) {
        Snapshot snapshot = read(context);
        return snapshot.readable ? snapshot.depots : Collections.emptyList();
    }

    public static boolean setEnabled(android.content.Context context, String depotId, boolean enabled) {
        if (context == null || clean(depotId).isEmpty()) return false;
        synchronized (LOCK) {
            Snapshot current = read(context);
            if (!current.readable) return false;
            ArrayList<Depot> next = new ArrayList<>();
            boolean found = false;
            for (Depot depot : current.depots) {
                if (depot.id.equals(depotId)) {
                    next.add(depot.withEnabled(enabled));
                    found = true;
                } else next.add(depot);
            }
            return found && write(context, next);
        }
    }

    public static boolean remove(android.content.Context context, String depotId) {
        if (context == null || clean(depotId).isEmpty()) return false;
        synchronized (LOCK) {
            Snapshot current = read(context);
            if (!current.readable) return false;
            ArrayList<Depot> next = new ArrayList<>();
            boolean removed = false;
            for (Depot depot : current.depots) {
                if (depot.id.equals(depotId)) removed = true;
                else next.add(depot);
            }
            return removed && write(context, next);
        }
    }

    private static boolean write(android.content.Context context, List<Depot> depots) {
        try {
            JSONArray rows = new JSONArray();
            for (Depot depot : depots) {
                rows.put(new JSONObject().put("id", depot.id).put("name", depot.name)
                        .put("url", depot.url).put("enabled", depot.enabled)
                        .put("cmsSiteCount", depot.cmsSiteCount)
                        .put("spiderSiteCount", depot.spiderSiteCount)
                        .put("importedAtMs", depot.importedAtMs));
            }
            new com.wodedianshi.tv.db.AppStateEditor(context.getApplicationContext())
                    .putString(KEY, rows.toString()).apply();
            return true;
        } catch (Exception failure) {
            return false;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
