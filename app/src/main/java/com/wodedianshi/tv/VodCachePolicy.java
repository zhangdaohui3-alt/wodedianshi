package com.wodedianshi.tv;

/** Freshness policy for completed VOD catalogue aggregates. */
public final class VodCachePolicy {
    static final int MAX_CACHE_ITEMS = 300;
    static final int MAX_CACHE_BYTES = 1536 * 1024;

    private VodCachePolicy() {}

    /** Bound persisted catalogue snapshots on low-memory TV devices. */
    static boolean canAppendCacheItem(int currentItems,int currentBytes,int nextItemBytes) {
        return currentItems >= 0 && currentItems < MAX_CACHE_ITEMS
                && currentBytes >= 0 && nextItemBytes >= 0
                && nextItemBytes <= MAX_CACHE_BYTES - currentBytes;
    }

    /** Freeze this key at request creation, never consult current UI region in a worker.
     * Search v11 deliberately does not reuse potentially cross-region v8 entries. */
    static String cacheKey(String category,String region) {
        if(category.startsWith("搜索：")){
            String normalizedRegion="国外".equals(region)?"国外":"中国";
            return "vod_cache_v11_"+CatalogueFingerprint.sha256(normalizedRegion+"\n"+category);
        }
        String revision=("多源精选".equals(category)||"精选电影".equals(category))?"9":"8";
        return "vod_cache_v"+revision+"_"+Integer.toHexString(category.hashCode());
    }

    public static boolean isFresh(long savedAtMs, long nowMs, long maxAgeMs) {
        return savedAtMs > 0L && nowMs >= savedAtMs
                && maxAgeMs > 0L && nowMs - savedAtMs < maxAgeMs;
    }
}
