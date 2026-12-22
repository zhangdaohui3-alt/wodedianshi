package com.wodedianshi.tv;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

/** Small configuration store; catalogue records remain in the existing VOD cache. */
public final class VodSourceRegistryStore {
    private static final String KEY = "vod_source_registry_v1";
    private static final Object REGISTRY_LOCK = new Object();
    private static final String HEALTH_KEY = "vod_source_health_v1";
    private static final String CATALOGUE_STATS_KEY = "vod_source_catalogue_stats_v1";
    private static final Object HEALTH_LOCK = new Object();

    /** A failed/corrupt read is deliberately different from a valid empty registry. */
    static final class RegistrySnapshot {
        final boolean readable;
        final ArrayList<VodSourceDefinition> sources;
        final int addedCount;

        RegistrySnapshot(boolean readable, ArrayList<VodSourceDefinition> sources) {
            this(readable, sources, 0);
        }

        RegistrySnapshot(boolean readable, ArrayList<VodSourceDefinition> sources, int addedCount) {
            this.readable = readable;
            this.sources = sources;
            this.addedCount = addedCount;
        }
    }

    private VodSourceRegistryStore() {}

    /**
     * Decode a previously persisted registry. A missing key is a valid empty
     * registry; malformed JSON or malformed rows are not. Mutations must never
     * replace the stored snapshot when this method reports unreadable.
     */
    static RegistrySnapshot decodeStored(String stored) {
        LinkedHashMap<String, VodSourceDefinition> decoded = new LinkedHashMap<>();
        try {
            JSONArray array = stored == null ? new JSONArray() : new JSONArray(stored);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) return unreadableSnapshot();
                String url = item.optString("url", "").trim();
                if (url.isEmpty()) return unreadableSnapshot();
                VodSourceDefinition.Kind kind = null;
                String storedKind = item.optString("kind", "");
                if (!storedKind.isEmpty()) {
                    try { kind = VodSourceDefinition.Kind.valueOf(storedKind); }
                    catch (IllegalArgumentException invalidKind) { return unreadableSnapshot(); }
                }
                JSONObject storedHeaders=item.optJSONObject("headers");
                LinkedHashMap<String,String> requestHeaders=new LinkedHashMap<>();
                if(storedHeaders!=null){
                    JSONArray headerNames=storedHeaders.names();
                    if(headerNames!=null)for(int h=0;h<headerNames.length()&&requestHeaders.size()<32;h++){
                        String headerName=headerNames.optString(h,"").trim();
                        String headerValue=storedHeaders.optString(headerName,"").trim();
                        if(headerName.isEmpty()||headerName.length()>128||headerValue.isEmpty()
                                ||headerValue.length()>4096||headerName.matches(".*[\\r\\n].*")
                                ||headerValue.matches(".*[\\r\\n].*"))continue;
                        requestHeaders.put(headerName,headerValue);
                    }
                }
                VodSourceDefinition source = VodSourceDefinition.fromUrl(
                        url, item.optString("name", ""), kind, item.optString("ext", ""),requestHeaders).withOrigin(parseOrigin(item.optString("origin", "IMPORTED")));
                source = source.withEnabled(item.optBoolean("enabled", true));
                decoded.put(source.id, source);
            }
            return new RegistrySnapshot(true, new ArrayList<>(decoded.values()));
        } catch (Exception ignored) {
            return unreadableSnapshot();
        }
    }

    private static VodSourceDefinition.Origin parseOrigin(String value) {
        try { return VodSourceDefinition.Origin.valueOf(value); }
        catch (Exception ignored) { return VodSourceDefinition.Origin.IMPORTED; }
    }

    private static RegistrySnapshot unreadableSnapshot() {
        return new RegistrySnapshot(false, new ArrayList<>());
    }

    static RegistrySnapshot readRegistry(Context context) {
        try {
            String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(KEY);
            return decodeStored(stored);
        } catch (Exception ignored) {
            return unreadableSnapshot();
        }
    }

    public static List<VodSourceDefinition> load(Context context) {
        RegistrySnapshot snapshot = readRegistry(context);
        return snapshot.readable
                ? snapshot.sources : Collections.<VodSourceDefinition>emptyList();
    }

    public static VodSourceHealthPolicy.Snapshot loadHealth(Context context, String sourceId) {
        try {
            String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(HEALTH_KEY);
            JSONObject root = new JSONObject(stored == null ? "{}" : stored);
            JSONObject row = root.optJSONObject(sourceId);
            if (row == null) return VodSourceHealthPolicy.initial();
            VodSourceHealthPolicy.State state;
            try { state = VodSourceHealthPolicy.State.valueOf(row.optString("state", "HEALTHY")); }
            catch (Exception ignored) { state = VodSourceHealthPolicy.State.HEALTHY; }
            return VodSourceHealthPolicy.restore(state, row.optInt("failures", 0),
                    row.optLong("lastSuccess", 0L), row.optLong("lastFailure", 0L),
                    row.optLong("nextAttempt", 0L));
        } catch (Exception ignored) {
            return VodSourceHealthPolicy.initial();
        }
    }

    public static boolean canAttempt(Context context, String sourceId, long nowMs) {
        return loadHealth(context, sourceId).canAttempt(nowMs);
    }

    /** Dimension-aware gate; API, resolution and output cooldowns never overwrite one another. */
    public static boolean canAttempt(Context context, String sourceId,
                                     HealthDimension dimension, long nowMs) {
        return loadHealth(context, sourceId, dimension).canAttempt(nowMs);
    }

    public enum HealthDimension { API, PLAYBACK_RESOLUTION, PLAYBACK_OUTPUT }

    /** Read a health dimension independently; legacy source rows remain the API dimension. */
    public static VodSourceHealthPolicy.Snapshot loadHealth(
            Context context, String sourceId, HealthDimension dimension) {
        if (dimension == null || dimension == HealthDimension.API) return loadHealth(context, sourceId);
        return loadHealth(context, sourceId + "::" + dimension.name());
    }

    /** Persist API health without allowing a catalogue success to erase playback failures. */
    public static void recordHealth(Context context, String sourceId, boolean success, long nowMs) {
        recordHealthKey(context, sourceId, success, nowMs);
    }

    /** Record resolution/output health in independent persisted circuits. */
    public static void recordHealth(Context context, String sourceId, HealthDimension dimension,
                                    boolean success, long nowMs) {
        if (dimension == null || dimension == HealthDimension.API) {
            recordHealth(context, sourceId, success, nowMs);
            return;
        }
        recordHealthKey(context, sourceId + "::" + dimension.name(), success, nowMs);
    }

    private static void recordHealthKey(Context context, String storageKey, boolean success, long nowMs) {
        String sourceId = storageKey;

        if (sourceId == null || sourceId.trim().isEmpty()) return;
        synchronized (HEALTH_LOCK) {
            try {
                Context app = context.getApplicationContext();
                String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(app)
                        .appStateDao().getValue(HEALTH_KEY);
                JSONObject root = new JSONObject(stored == null ? "{}" : stored);
                VodSourceHealthPolicy.Snapshot previous = loadHealth(app, sourceId);
                VodSourceHealthPolicy.Snapshot next = success
                        ? VodSourceHealthPolicy.recordSuccess(previous, nowMs)
                        : VodSourceHealthPolicy.recordFailure(previous, nowMs);
                root.put(sourceId, toHealthJson(next));
                new com.wodedianshi.tv.db.AppStateEditor(app)
                        .putString(HEALTH_KEY, root.toString()).apply();
            } catch (Exception ignored) {
                // Health bookkeeping must never break catalogue search.
            }
        }
    }

    /** Manual source state changes revoke old cooldowns so the user can retry immediately. */
    public static void resetHealth(Context context, String sourceId) {
        if (sourceId == null || sourceId.trim().isEmpty()) return;
        synchronized (HEALTH_LOCK) {
            try {
                Context app = context.getApplicationContext();
                String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(app)
                        .appStateDao().getValue(HEALTH_KEY);
                JSONObject root = new JSONObject(stored == null ? "{}" : stored);
                root.put(sourceId, toHealthJson(VodSourceHealthPolicy.reset()));
                root.remove(sourceId + "::PLAYBACK_RESOLUTION");
                root.remove(sourceId + "::PLAYBACK_OUTPUT");
                new com.wodedianshi.tv.db.AppStateEditor(app)
                        .putString(HEALTH_KEY, root.toString()).apply();
                VodSourceRecoveryAdapter.clearSafeMode(app, sourceId);
            } catch (Exception ignored) {
                // A corrupt health snapshot is not overwritten by a manual reset.
            }
        }
    }

    /** Remove the health row when its source is deleted; preserve every other source. */
    private static void removeHealth(Context context, String sourceId) {
        if (sourceId == null || sourceId.trim().isEmpty()) return;
        synchronized (HEALTH_LOCK) {
            try {
                Context app = context.getApplicationContext();
                String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(app)
                        .appStateDao().getValue(HEALTH_KEY);
                JSONObject root = new JSONObject(stored == null ? "{}" : stored);
                root.remove(sourceId);
                root.remove(sourceId + "::PLAYBACK_RESOLUTION");
                root.remove(sourceId + "::PLAYBACK_OUTPUT");
                new com.wodedianshi.tv.db.AppStateEditor(app)
                        .putString(HEALTH_KEY, root.toString()).apply();
                String statsStored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(app)
                        .appStateDao().getValue(CATALOGUE_STATS_KEY);
                JSONObject statsRoot = new JSONObject(statsStored == null ? "{}" : statsStored);
                statsRoot.remove(sourceId);
                new com.wodedianshi.tv.db.AppStateEditor(app)
                        .putString(CATALOGUE_STATS_KEY, statsRoot.toString()).apply();
            } catch (Exception ignored) {
                // Health cleanup must never compromise the source registry.
            }
        }
    }

    private static JSONObject toHealthJson(VodSourceHealthPolicy.Snapshot snapshot)
            throws org.json.JSONException {
        return new JSONObject().put("state", snapshot.state.name())
                .put("failures", snapshot.consecutiveFailures)
                .put("lastSuccess", snapshot.lastSuccessAtMs)
                .put("lastFailure", snapshot.lastFailureAtMs)
                .put("nextAttempt", snapshot.nextAttemptAtMs);
    }


    /** Per-source catalogue observations; counts are distinct catalogue titles, not playback proof. */
    static final class CatalogueStats {
        /** Historical union of distinct titles observed from this source, not the latest page count. */
        final int titleCount;
        final int lastTitleCount;
        final int successes;
        final int failures;
        final boolean lastSuccess;
        final long lastScanAtMs;
        final long lastResponseMs;
        final long averageResponseMs;
        CatalogueStats(int titleCount, int lastTitleCount, int successes, int failures,
                       boolean lastSuccess, long lastScanAtMs, long lastResponseMs,
                       long averageResponseMs) {
            this.titleCount = Math.max(0, titleCount);
            this.lastTitleCount = Math.max(0, lastTitleCount);
            this.successes = Math.max(0, successes);
            this.failures = Math.max(0, failures);
            this.lastSuccess = lastSuccess;
            this.lastScanAtMs = Math.max(0L, lastScanAtMs);
            this.lastResponseMs = Math.max(0L, lastResponseMs);
            this.averageResponseMs = Math.max(0L, averageResponseMs);
        }
        double successRate() {
            long total = (long) successes + (long) failures;
            return total == 0L ? 0d : (double) successes / (double) total;
        }
    }

    static CatalogueStats decodeCatalogueStats(String stored, String sourceId) {
        try {
            JSONObject row = new JSONObject(stored == null ? "{}" : stored).optJSONObject(sourceId);
            if (row == null) return new CatalogueStats(0, 0, 0, 0, false, 0L, 0L, 0L);
            return new CatalogueStats(row.optInt("titles", 0), row.optInt("lastTitles", 0),
                    row.optInt("successes", 0), row.optInt("failures", 0),
                    row.optBoolean("lastSuccess", false), row.optLong("lastScan", 0L),
                    row.optLong("lastResponseMs", 0L), row.optLong("averageMs", 0L));
        } catch (Exception ignored) {
            return new CatalogueStats(0, 0, 0, 0, false, 0L, 0L, 0L);
        }
    }

    static CatalogueStats loadCatalogueStats(Context context, String sourceId) {
        try {
            String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(CATALOGUE_STATS_KEY);
            return decodeCatalogueStats(stored, sourceId);
        } catch (Exception ignored) {
            return new CatalogueStats(0, 0, 0, 0, false, 0L, 0L, 0L);
        }
    }

    /** Record a completed provider catalogue request without calling metadata-only rows playable. */
    public static void recordCatalogueScan(Context context, String sourceId,
                                           List<String> titles, long responseMs,
                                           boolean success, long nowMs) {
        if (sourceId == null || sourceId.trim().isEmpty()) return;
        synchronized (HEALTH_LOCK) {
            try {
                Context app = context.getApplicationContext();
                String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(app)
                        .appStateDao().getValue(CATALOGUE_STATS_KEY);
                JSONObject root = new JSONObject(stored == null ? "{}" : stored);
                JSONObject previous = root.optJSONObject(sourceId);
                java.util.HashSet<String> distinct = new java.util.HashSet<>();
                if (previous != null) {
                    JSONArray oldKeys = previous.optJSONArray("titleKeys");
                    if (oldKeys != null) for (int i = 0; i < oldKeys.length() && distinct.size() < 5000; i++) {
                        String oldKey = oldKeys.optString(i, "");
                        if (!oldKey.isEmpty()) distinct.add(oldKey);
                    }
                }
                int successes = previous == null ? 0 : previous.optInt("successes", 0);
                int failures = previous == null ? 0 : previous.optInt("failures", 0);
                long averageMs = previous == null ? 0L : previous.optLong("averageMs", 0L);
                long safeResponse = Math.max(0L, responseMs);
                java.util.HashSet<String> currentDistinct = new java.util.HashSet<>();
                if (success) {
                    if (titles != null) for (String title : titles) {
                        if (title == null) continue;
                        String key = VodTitleIdentityPolicy.normalize(title);
                        if (key == null || key.length() < 2) continue;
                        if (currentDistinct.size() < 5000) currentDistinct.add(key);
                        if (distinct.size() < 5000) distinct.add(key);
                    }
                    successes = successes == Integer.MAX_VALUE ? successes : successes + 1;
                    averageMs = averageMs == 0L ? safeResponse
                            : (averageMs / 4L) * 3L + safeResponse / 4L;
                } else {
                    failures = failures == Integer.MAX_VALUE ? failures : failures + 1;
                }
                JSONArray titleKeys = new JSONArray();
                for (String key : distinct) titleKeys.put(key);
                root.put(sourceId, new JSONObject()
                        .put("titles", distinct.size())
                        .put("titleKeys", titleKeys)
                        .put("lastTitles", currentDistinct.size())
                        .put("lastSuccess", success)
                        .put("lastResponseMs", safeResponse)
                        .put("successes", successes)
                        .put("failures", failures)
                        .put("lastScan", Math.max(0L, nowMs))
                        .put("averageMs", averageMs));
                new com.wodedianshi.tv.db.AppStateEditor(app)
                        .putString(CATALOGUE_STATS_KEY, root.toString()).apply();
            } catch (Exception ignored) {
                // Ranking telemetry is best-effort and must never interrupt source scanning.
            }
        }
    }

    /** Stable order: distinct catalogue titles, observed request success rate, recency, latency. */
    /** Quality queue: prefer healthy API/output history, then reliable and fast catalogues.
     * Catalogue size is deliberately a tie-breaker, not the primary quality signal. */
    static java.util.HashMap<String, CatalogueStats> loadCatalogueStatsSnapshot(
            Context context, List<VodSourceDefinition> sources) {
        java.util.HashMap<String, CatalogueStats> result = new java.util.HashMap<>();
        if (sources == null || sources.isEmpty()) return result;
        try {
            String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(CATALOGUE_STATS_KEY);
            JSONObject root = new JSONObject(stored == null ? "{}" : stored);
            for (VodSourceDefinition source : sources) {
                if (source != null) result.put(source.id, decodeCatalogueStats(root, source.id));
            }
        } catch (Exception ignored) {
            for (VodSourceDefinition source : sources) {
                if (source != null) result.put(source.id,
                        new CatalogueStats(0, 0, 0, 0, false, 0L, 0L, 0L));
            }
        }
        return result;
    }

    private static CatalogueStats decodeCatalogueStats(JSONObject root, String sourceId) {
        JSONObject row = root == null ? null : root.optJSONObject(sourceId);
        if (row == null) return new CatalogueStats(0, 0, 0, 0, false, 0L, 0L, 0L);
        return new CatalogueStats(row.optInt("titles", 0), row.optInt("lastTitles", 0),
                row.optInt("successes", 0), row.optInt("failures", 0),
                row.optBoolean("lastSuccess", false), row.optLong("lastScan", 0L),
                row.optLong("lastResponseMs", 0L), row.optLong("averageMs", 0L));
    }

    private static VodSourceHealthPolicy.Snapshot decodeHealthSnapshot(JSONObject root, String key) {
        JSONObject row = root == null ? null : root.optJSONObject(key);
        if (row == null) return VodSourceHealthPolicy.initial();
        VodSourceHealthPolicy.State state;
        try { state = VodSourceHealthPolicy.State.valueOf(row.optString("state", "HEALTHY")); }
        catch (Exception ignored) { state = VodSourceHealthPolicy.State.HEALTHY; }
        return VodSourceHealthPolicy.restore(state, row.optInt("failures", 0),
                row.optLong("lastSuccess", 0L), row.optLong("lastFailure", 0L),
                row.optLong("nextAttempt", 0L));
    }

    static void sortByCatalogueStats(Context context, ArrayList<VodSourceDefinition> sources) {
        sortByCatalogueStats(context, sources, loadCatalogueStatsSnapshot(context, sources));
    }

    static void sortByCatalogueStats(Context context, ArrayList<VodSourceDefinition> sources,
                                     java.util.Map<String, CatalogueStats> stats) {
        if (sources == null || sources.size() < 2) return;
        final java.util.HashMap<String, VodSourceHealthPolicy.Snapshot> apiHealth = new java.util.HashMap<>();
        final java.util.HashMap<String, VodSourceHealthPolicy.Snapshot> outputHealth = new java.util.HashMap<>();
        final java.util.HashMap<String, VodSourceHealthPolicy.Snapshot> resolutionHealth = new java.util.HashMap<>();
        try {
            String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(HEALTH_KEY);
            JSONObject root = new JSONObject(stored == null ? "{}" : stored);
            for (VodSourceDefinition source : sources) {
                if (source == null) continue;
                apiHealth.put(source.id, decodeHealthSnapshot(root, source.id));
                outputHealth.put(source.id, decodeHealthSnapshot(root, source.id + "::PLAYBACK_OUTPUT"));
                resolutionHealth.put(source.id, decodeHealthSnapshot(root, source.id + "::PLAYBACK_RESOLUTION"));
            }
        } catch (Exception ignored) {
            for (VodSourceDefinition source : sources) {
                if (source == null) continue;
                apiHealth.put(source.id, VodSourceHealthPolicy.initial());
                outputHealth.put(source.id, VodSourceHealthPolicy.initial());
                resolutionHealth.put(source.id, VodSourceHealthPolicy.initial());
            }
        }
        java.util.Collections.sort(sources, (left, right) -> {
            CatalogueStats a = stats.get(left.id);
            CatalogueStats b = stats.get(right.id);
            if (a == null) a = new CatalogueStats(0, 0, 0, 0, false, 0L, 0L, 0L);
            if (b == null) b = new CatalogueStats(0, 0, 0, 0, false, 0L, 0L, 0L);
            VodSourceHealthPolicy.Snapshot apiA = apiHealth.get(left.id);
            VodSourceHealthPolicy.Snapshot apiB = apiHealth.get(right.id);
            VodSourceHealthPolicy.Snapshot outA = outputHealth.get(left.id);
            VodSourceHealthPolicy.Snapshot outB = outputHealth.get(right.id);
            VodSourceHealthPolicy.Snapshot resA = resolutionHealth.get(left.id);
            VodSourceHealthPolicy.Snapshot resB = resolutionHealth.get(right.id);
            int compare = Integer.compare(healthRank(apiA), healthRank(apiB));
            if (compare != 0) return compare;
            compare = Integer.compare(healthRank(outA), healthRank(outB));
            if (compare != 0) return compare;
            compare = Integer.compare(healthRank(resA), healthRank(resB));
            if (compare != 0) return compare;
            compare = Double.compare(b.successRate(), a.successRate());
            if (compare != 0) return compare;
            compare = Boolean.compare(b.lastSuccess, a.lastSuccess);
            if (compare != 0) return compare;
            compare = Long.compare(b.lastScanAtMs, a.lastScanAtMs);
            if (compare != 0) return compare;
            if (a.averageResponseMs == 0L && b.averageResponseMs != 0L) return 1;
            if (b.averageResponseMs == 0L && a.averageResponseMs != 0L) return -1;
            compare = Long.compare(a.averageResponseMs, b.averageResponseMs);
            if (compare != 0) return compare;
            return Integer.compare(b.titleCount, a.titleCount);
        });
    }

    private static int healthRank(VodSourceHealthPolicy.Snapshot snapshot) {
        if (snapshot == null || (snapshot.lastSuccessAtMs == 0L && snapshot.lastFailureAtMs == 0L)) return 1;
        if (snapshot.state == VodSourceHealthPolicy.State.HEALTHY) return 0;
        if (snapshot.state == VodSourceHealthPolicy.State.DEGRADED) return 1;
        return 2;
    }

    public static boolean setEnabled(Context context, String sourceId, boolean enabled) {
        synchronized (REGISTRY_LOCK) {
            RegistrySnapshot snapshot = readRegistry(context);
            if (!snapshot.readable) return false;
            ArrayList<VodSourceDefinition> updated = new ArrayList<>();
            boolean found = false;
            for (VodSourceDefinition source : snapshot.sources) {
                if (source.id.equals(sourceId)) {
                    updated.add(source.withEnabled(enabled));
                    found = true;
                } else updated.add(source);
            }
            boolean saved = found && saveRegistry(context, updated);
            if (saved) resetHealth(context, sourceId);
            return saved;
        }
    }

    public static boolean remove(Context context, String sourceId) {
        synchronized (REGISTRY_LOCK) {
            RegistrySnapshot snapshot = readRegistry(context);
            if (!snapshot.readable) return false;
            ArrayList<VodSourceDefinition> updated = new ArrayList<>();
            boolean removed = false;
            for (VodSourceDefinition source : snapshot.sources) {
                if (source.id.equals(sourceId)) removed = true;
                else updated.add(source);
            }
            boolean saved = removed && saveRegistry(context, updated);
            if (saved) removeHealth(context, sourceId);
            return saved;
        }
    }

    private static boolean saveRegistry(Context context, List<VodSourceDefinition> sources) {
        JSONArray array = new JSONArray();
        try {
            for (VodSourceDefinition source : sources) {
                JSONObject item = new JSONObject();
                item.put("id", source.id);
                item.put("name", source.name);
                item.put("url", source.url);
                item.put("kind", source.kind.name());
                item.put("ext", source.extension);
                item.put("headers", new JSONObject(source.requestHeaders));
                item.put("origin", source.origin.name());
                item.put("enabled", source.enabled);
                array.put(item);
            }
            new com.wodedianshi.tv.db.AppStateEditor(context.getApplicationContext())
                    .putString(KEY, array.toString()).apply();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Pure merge decision shared by persistence and JVM tests. */
    static RegistrySnapshot mergeSnapshot(RegistrySnapshot snapshot,
                                          List<VodSourceDefinition> incoming) {
        if (snapshot == null || !snapshot.readable) return unreadableSnapshot();
        LinkedHashMap<String, VodSourceDefinition> merged = new LinkedHashMap<>();
        for (VodSourceDefinition source : snapshot.sources) merged.put(source.id, source);
        int added = 0;
        if (incoming != null) {
            for (VodSourceDefinition candidate : incoming) {
                if (candidate == null) continue;
                VodSourceDefinition existing = merged.get(candidate.id);
                if (existing == null) {
                    merged.put(candidate.id, candidate);
                    added++;
                } else {
                    merged.put(candidate.id, candidate.withEnabled(existing.enabled).withOrigin(existing.origin));
                }
            }
        }
        return new RegistrySnapshot(true, new ArrayList<>(merged.values()), added);
    }

    /** Merge new upstream entries while preserving a user's local enabled/disabled choice. */
    public static int merge(Context context, List<VodSourceDefinition> incoming) {
        if (incoming == null || incoming.isEmpty()) return 0;
        synchronized (REGISTRY_LOCK) {
            RegistrySnapshot merged = mergeSnapshot(readRegistry(context), incoming);
            if (!merged.readable) return -1;
            return saveRegistry(context, merged.sources) ? merged.addedCount : -1;
        }
    }
}
