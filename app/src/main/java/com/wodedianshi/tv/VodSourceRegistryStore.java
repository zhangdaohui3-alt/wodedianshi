package com.wodedianshi.tv;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Small configuration store; catalogue records remain in the existing VOD cache. */
public final class VodSourceRegistryStore {
    private static final String KEY = "vod_source_registry_v1";

    private VodSourceRegistryStore() {}

    public static List<VodSourceDefinition> load(Context context) {
        LinkedHashMap<String, VodSourceDefinition> result = new LinkedHashMap<>();
        try {
            String stored = com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(KEY);
            JSONArray array = new JSONArray(stored == null ? "[]" : stored);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String url = item.optString("url", "");
                if (url.isEmpty()) continue;
                VodSourceDefinition source = VodSourceDefinition.fromUrl(
                        url, item.optString("name", ""));
                source = source.withEnabled(item.optBoolean("enabled", true));
                result.put(source.id, source);
            }
        } catch (Exception ignored) {
            // A malformed newer snapshot must not crash the app or erase the last value.
        }
        return new ArrayList<>(result.values());
    }

    /** Merge new upstream entries while preserving a user's local enabled/disabled choice. */
    public static int merge(Context context, List<VodSourceDefinition> incoming) {
        if (incoming == null || incoming.isEmpty()) return 0;
        LinkedHashMap<String, VodSourceDefinition> merged = new LinkedHashMap<>();
        for (VodSourceDefinition source : load(context)) merged.put(source.id, source);
        int added = 0;
        for (VodSourceDefinition candidate : incoming) {
            if (candidate == null) continue;
            VodSourceDefinition existing = merged.get(candidate.id);
            if (existing == null) {
                merged.put(candidate.id, candidate);
                added++;
            } else {
                merged.put(candidate.id, candidate.withEnabled(existing.enabled));
            }
        }
        JSONArray array = new JSONArray();
        try {
            for (VodSourceDefinition source : merged.values()) {
                JSONObject item = new JSONObject();
                item.put("id", source.id);
                item.put("name", source.name);
                item.put("url", source.url);
                item.put("kind", source.kind.name());
                item.put("enabled", source.enabled);
                array.put(item);
            }
            new com.wodedianshi.tv.db.AppStateEditor(context.getApplicationContext())
                    .putString(KEY, array.toString()).apply();
        } catch (Exception ignored) {
            return 0;
        }
        return added;
    }
}
