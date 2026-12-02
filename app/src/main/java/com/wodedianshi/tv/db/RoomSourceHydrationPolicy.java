package com.wodedianshi.tv.db;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Pure bounds and version rules for lazy Room source hydration. */
final class RoomSourceHydrationPolicy {
    static final int MAX_CHANNEL_IDS_PER_QUERY = 64;

    private RoomSourceHydrationPolicy() {}

    static List<List<String>> batches(List<String> ids) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.isEmpty()) unique.add(id);
            }
        }
        ArrayList<List<String>> result = new ArrayList<>();
        ArrayList<String> current = new ArrayList<>(MAX_CHANNEL_IDS_PER_QUERY);
        for (String id : unique) {
            current.add(id);
            if (current.size() == MAX_CHANNEL_IDS_PER_QUERY) {
                result.add(Collections.unmodifiableList(current));
                current = new ArrayList<>(MAX_CHANNEL_IDS_PER_QUERY);
            }
        }
        if (!current.isEmpty()) result.add(Collections.unmodifiableList(current));
        return Collections.unmodifiableList(result);
    }

    static boolean isCurrent(long expectedVersion, long actualVersion) {
        return expectedVersion > 0L && expectedVersion == actualVersion;
    }
}
