package com.wodedianshi.tv;

import java.util.Arrays;

/**
 * Ordered public *discovery* directories, not an authorization or playback
 * guarantee. China and regional feeds are visited before worldwide indexes.
 * Round-robin paging keeps the large local aggregator from blocking later feeds.
 */
public final class SourceDiscoveryFeedCatalog {
    private SourceDiscoveryFeedCatalog() {}

    // Ordered phases. Moving or adding an entry requires updating the boundary
    // and triggers the worker's existing feed fingerprint reset on upgrade.
    public static final int MAINLAND_FEED_COUNT = 16;
    public static final int CHINESE_REGION_FEED_COUNT = 19;
    // This public aggregator contains both mainland and foreign rows.
    // It is visited early for county stations, but only its verified mainland
    // metadata is probed in the first-build China priority phase.
    public static final int MIXED_MAINLAND_FEED_INDEX = 4;
    // Daily refreshed China master list; only its exact Migu CDN rows are consumed.
    public static final int MIGU_LIVE_FEED_INDEX = 15;

    private static final String[] FEEDS = {
        "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_cctv.m3u8",
        "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_cctv_status.m3u8",
        "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_province.m3u8",
        "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_province_status.m3u8",
        // An independently curated feed groups county and provincial stations.
        // Put it before the larger global feeds; it was previously last.
        "https://raw.githubusercontent.com/cs3306/IPTV-Sources/main/data/output/iptv_collection.m3u",
        "https://raw.githubusercontent.com/iptv-org/iptv/master/streams/cn.m3u",
        "https://iptv-org.github.io/iptv/countries/cn.m3u",
        "https://iptv-org.github.io/iptv/languages/zho.m3u",
        "https://raw.githubusercontent.com/Guovin/iptv-api/gd/output/result.m3u",
        "https://live.zbds.top/tv/iptv4.m3u",
        // Daily refreshed city/county directory: add as candidates only; the
        // existing per-stream preflight rejects dead or unsuitable endpoints.
        "https://raw.githubusercontent.com/cupid940322/iptv-playlist/main/china-local.m3u8",
        // Independently maintained China-only auto-refresh playlist (15-minute
        // upstream cadence); candidates still pass this app's own preflight.
        "https://raw.githubusercontent.com/hujingguang/ChinaIPTV/main/cnTV_AutoUpdate.m3u8",
        // Daily ffprobe-verified IPv4/IPv6 directory; preflight still decides
        // which China-tagged endpoints are usable on this device/network.
        "https://raw.githubusercontent.com/zyq1120/iptv-playlist/main/iptv-ffprobe-only.m3u",
        // Dedicated China 4K candidates; never promote them without local preflight.
        "https://raw.githubusercontent.com/zyq1120/iptv-4k/main/4k.m3u",
        // Broad China master playlist independently exposes multiple CCTV-9 routes.
        // Keep it before Migu and validate every candidate locally before publishing.
        "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_all.m3u8",
        // Daily maintained China feed; the worker filters this index to exact Migu CDN URLs only.
        "https://raw.githubusercontent.com/CCSH/IPTV/refs/heads/main/live.m3u",
        "https://iptv-org.github.io/iptv/countries/hk.m3u",
        "https://iptv-org.github.io/iptv/countries/mo.m3u",
        "https://iptv-org.github.io/iptv/countries/tw.m3u",
        "https://iptv-org.github.io/iptv/countries/us.m3u",
        "https://iptv-org.github.io/iptv/categories/news.m3u",
        "https://iptv-org.github.io/iptv/categories/entertainment.m3u",
        "https://iptv-org.github.io/iptv/categories/movies.m3u",
        "https://iptv-org.github.io/iptv/categories/music.m3u",
        "https://iptv-org.github.io/iptv/categories/kids.m3u",
        "https://iptv-org.github.io/iptv/categories/documentary.m3u",
        "https://iptv-org.github.io/iptv/categories/weather.m3u",
        "https://iptv-org.github.io/iptv/categories/education.m3u",
        // Public discovery feeds must still be screened for reachability and
        // appropriate playback rights. Do not promote addresses blindly.
        "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
        "https://biskyt.github.io/legalFreeIPTVplaylist/live.m3u",
        "https://raw.githubusercontent.com/freecasthub/public-iptv/main/playlist.m3u",
        "https://iptv-org.github.io/iptv/index.m3u"
    };

    static {
        if (FEEDS.length <= CHINESE_REGION_FEED_COUNT
                || CHINESE_REGION_FEED_COUNT <= MAINLAND_FEED_COUNT
                || MIXED_MAINLAND_FEED_INDEX >= MAINLAND_FEED_COUNT
                || MIGU_LIVE_FEED_INDEX != MAINLAND_FEED_COUNT - 1
                || !FEEDS[MIXED_MAINLAND_FEED_INDEX].contains("/cs3306/IPTV-Sources/")
                || !FEEDS[MIGU_LIVE_FEED_INDEX].contains("/CCSH/IPTV/refs/heads/main/live.m3u"))
            throw new IllegalStateException("Invalid China-first feed boundaries");
    }

    /** Stable identity for the exact configured playlist URL; not a provider entitlement. */
    public static String sourceId(String feedUrl) {
        if (feedUrl == null || feedUrl.trim().isEmpty()) return "";
        String normalized = feedUrl.trim();
        return "m3u-" + CatalogueFingerprint.sha256(normalized).substring(0, 24);
    }

    public static boolean isMixedMainlandFeed(int index) {
        return index == MIXED_MAINLAND_FEED_INDEX;
    }

    public static boolean isMiguLiveFeed(int index) {
        return index == MIGU_LIVE_FEED_INDEX;
    }

    /** The dedicated CCTV and provincial feeds occupy 0..3. The remaining
     * mainland feeds are broad directories, where local coverage gets a turn
     * before more national backups. Keep persisted feed indices unchanged. */
    static boolean isBroadMainlandFeed(int index) {
        return index>=MIXED_MAINLAND_FEED_INDEX&&index<MAINLAND_FEED_COUNT;
    }

    public static String[] feeds() {
        return Arrays.copyOf(FEEDS, FEEDS.length);
    }
}
