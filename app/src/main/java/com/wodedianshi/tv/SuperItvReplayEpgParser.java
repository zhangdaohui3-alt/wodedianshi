package com.wodedianshi.tv;

import com.wodedianshi.tv.db.ReplayEpgProgrammeEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Parses the observed Super iTV replay EPG wire shape:
 * [{t, path, status, st, et}, ...].
 * Time values are retained as provider epoch values; conversion is deferred
 * until the provider's time unit is established by the playback adapter.
 */
public final class SuperItvReplayEpgParser {
    private SuperItvReplayEpgParser() {}

    public static List<ReplayEpgProgrammeEntity> parse(String payload, String feedId,
            String channelId, String providerChannelId, long fetchedAt) {
        if (empty(payload) || empty(feedId) || empty(channelId)
                || empty(providerChannelId) || fetchedAt <= 0L) {
            return Collections.emptyList();
        }
        try {
            JSONArray array = new JSONArray(payload);
            LinkedHashMap<String, ReplayEpgProgrammeEntity> unique = new LinkedHashMap<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String title = clean(item.optString("t", ""));
                String path = clean(item.optString("path", ""));
                String status = clean(item.optString("status", ""));
                long start = item.optLong("st", 0L);
                long end = item.optLong("et", 0L);
                if (title.isEmpty() || start <= 0L || end <= start) continue;
                String key = start + "|" + end + "|" + title + "|" + path;
                if (!unique.containsKey(key)) {
                    unique.put(key, new ReplayEpgProgrammeEntity(feedId, channelId,
                            providerChannelId, start, end, title, path, status, fetchedAt));
                }
            }
            return Collections.unmodifiableList(new ArrayList<>(unique.values()));
        } catch (JSONException malformed) {
            return Collections.emptyList();
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean empty(String value) {
        return clean(value).isEmpty();
    }
}
