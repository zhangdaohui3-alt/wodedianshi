package com.wodedianshi.tv.db;

import android.content.Context;

import com.wodedianshi.tv.TvBoxSourceConfigParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Imports provider metadata into Room without touching VOD history, favorites,
 * live-channel tables, or playback state. Re-importing a key preserves the
 * user's enabled choice and accumulated health observations.
 */
public final class VodSourceRegistryStore {
    private VodSourceRegistryStore() { }

    public static final class ImportResult {
        public final int accepted;
        public final int rejected;
        public final int inserted;
        public final int updated;

        ImportResult(int accepted, int rejected, int inserted, int updated) {
            this.accepted = accepted;
            this.rejected = rejected;
            this.inserted = inserted;
            this.updated = updated;
        }
    }

    public static ImportResult importJson(Context context, String json, long now) {
        if (context == null) throw new IllegalArgumentException("Context is required");
        long timestamp = Math.max(0L, now);
        TvBoxSourceConfigParser.Result parsed = TvBoxSourceConfigParser.parse(json);
        AppDatabase db = RoomDatabaseProvider.get(context);
        VodSourceDao dao = db.vodSourceDao();
        final int[] counts = new int[2];

        db.runInTransaction(() -> {
            List<VodSourceEntity> previous = dao.getAll();
            Map<String, VodSourceEntity> byKey = new HashMap<>();
            for (VodSourceEntity item : previous) byKey.put(item.sourceKey, item);

            ArrayList<VodSourceEntity> writes = new ArrayList<>();
            for (TvBoxSourceConfigParser.Source source : parsed.sources) {
                VodSourceEntity old = byKey.get(source.key);
                if (old == null) {
                    counts[0]++;
                    writes.add(new VodSourceEntity(source.key, source.name, source.api,
                            source.ext, 0, source.searchable, source.quickSearch,
                            source.filterable, true, timestamp, timestamp, 0L, 0L,
                            0, ""));
                } else {
                    counts[1]++;
                    writes.add(new VodSourceEntity(source.key, source.name, source.api,
                            source.ext, 0, source.searchable, source.quickSearch,
                            source.filterable, old.enabled, old.importedAt, timestamp,
                            old.lastSuccessAt, old.lastFailureAt,
                            old.consecutiveFailures, old.lastError));
                }
            }
            if (!writes.isEmpty()) dao.putAll(writes);
        });
        return new ImportResult(parsed.sources.size(), parsed.rejectedCount,
                counts[0], counts[1]);
    }

    public static List<VodSourceEntity> getAll(Context context) {
        return RoomDatabaseProvider.get(context).vodSourceDao().getAll();
    }

    public static boolean setEnabled(Context context, String sourceKey,
            boolean enabled, long now) {
        if (context == null || sourceKey == null || sourceKey.trim().isEmpty()) return false;
        return RoomDatabaseProvider.get(context).vodSourceDao()
                .setEnabled(sourceKey, enabled, Math.max(0L, now)) > 0;
    }

    public static boolean remove(Context context, String sourceKey) {
        if (context == null || sourceKey == null || sourceKey.trim().isEmpty()) return false;
        return RoomDatabaseProvider.get(context).vodSourceDao().deleteByKey(sourceKey) > 0;
    }
}
