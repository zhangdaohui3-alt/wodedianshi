package com.wodedianshi.tv.db;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Pure merge policy for all Room rows represented by one logical live channel. */
public final class LiveSourceHydrationPolicy {
    public static final class Result {
        public final List<String> urls;
        public final String activeUrl;

        private Result(List<String> urls, String activeUrl) {
            this.urls = Collections.unmodifiableList(new ArrayList<>(urls));
            this.activeUrl = activeUrl == null ? "" : activeUrl;
        }
    }

    /**
     * Preserve each Room row's ranked source order, then append missing persisted
     * primary routes. A valid persisted active URL wins over the lightweight
     * placeholder/requested URL; damaged indices never select an arbitrary row.
     */
    public static Result merge(
            List<RoomCatalogueReader.LightweightChannelRecord> records,
            Map<String, RoomCatalogueReader.HydratedChannelSources> hydrated,
            String requestedUrl) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        String persistedActive = "";
        if (records != null) {
            for (RoomCatalogueReader.LightweightChannelRecord record : records) {
                if (record == null || record.roomChannelId == null) continue;
                RoomCatalogueReader.HydratedChannelSources row =
                        hydrated == null ? null : hydrated.get(record.roomChannelId);
                if (row == null) continue;
                if (persistedActive.isEmpty() && row.persistedSelectionResolved
                        && !row.activeSourceUrl.isEmpty()) {
                    persistedActive = row.activeSourceUrl;
                }
                for (BackupSourceEntity source : row.sources) {
                    if (source != null && source.url != null && !source.url.isEmpty()) {
                        urls.add(source.url);
                    }
                }
            }
            // Preserve primaries as a last-resort route without allowing them
            // to jump ahead of the ordered backup relation.
            for (RoomCatalogueReader.LightweightChannelRecord record : records) {
                if (record != null && record.fallbackUrl != null
                        && !record.fallbackUrl.isEmpty()) urls.add(record.fallbackUrl);
            }
        }
        if (urls.isEmpty() && records != null) {
            for (RoomCatalogueReader.LightweightChannelRecord record : records) {
                if (record != null && record.url != null && !record.url.isEmpty()) {
                    urls.add(record.url);
                    break;
                }
            }
        }
        String active = urls.contains(persistedActive) ? persistedActive
                : requestedUrl != null && urls.contains(requestedUrl) ? requestedUrl
                : urls.isEmpty() ? "" : urls.iterator().next();
        return new Result(new ArrayList<>(urls), active);
    }

    /** Remove stale URL-index entries owned by one logical channel, preserving other owners. */
    public static <K, V> void removeMappingsOwnedBy(Map<K, V> index, V owner) {
        if (index == null || owner == null) return;
        java.util.Iterator<Map.Entry<K, V>> iterator = index.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue() == owner) iterator.remove();
        }
    }

    private LiveSourceHydrationPolicy() {}
}
