package com.wodedianshi.tv;

/** Freshness policy for completed VOD catalogue aggregates. */
public final class VodCachePolicy {
    static final int MAX_CACHE_ITEMS = 500;
    static final int MAX_CACHE_BYTES = 3 * 1024 * 1024;

    private VodCachePolicy() {}

    /** Bound persisted catalogue snapshots on low-memory TV devices. */
    static boolean canAppendCacheItem(int currentItems,int currentBytes,int nextItemBytes) {
        return currentItems >= 0 && currentItems < MAX_CACHE_ITEMS
                && currentBytes >= 0 && nextItemBytes >= 0
                && nextItemBytes <= MAX_CACHE_BYTES - currentBytes;
    }

    /** China-only v12 abandons legacy caches that may contain foreign or metadata-only cards. */
    static String cacheKey(String category,String region) {
        return "vod_cache_v12_"+CatalogueFingerprint.sha256("中国\n"+category);
    }

    public static boolean isFresh(long savedAtMs, long nowMs, long maxAgeMs) {
        return savedAtMs > 0L && nowMs >= savedAtMs
                && maxAgeMs > 0L && nowMs - savedAtMs < maxAgeMs;
    }
}
