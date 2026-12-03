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
    public static final int MAINLAND_FEED_COUNT = 10;
    public static final int CHINESE_REGION_FEED_COUNT = 13;
    // This public aggregator contains both mainland and foreign rows.
    // It is visited early for county stations, but only its verified mainland
    // metadata is probed in the first-build China priority phase.
    public static final int MIXED_MAINLAND_FEED_INDEX = 4;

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


    // Stable identities are independent of feed ordering, display names and mutable URLs.
    // Never derive these IDs from array positions or catalogue scopes.
    private static final String[] SOURCE_IDS = {
        "builtin.cn.cctv",
        "builtin.cn.cctv-status",
        "builtin.cn.province",
        "builtin.cn.province-status",
        "builtin.cn.community-collection",
        "builtin.cn.iptv-org",
        "builtin.cn.country",
        "builtin.zh.language",
        "builtin.cn.guovin",
        "builtin.cn.zbds",
        "builtin.hk.country",
        "builtin.mo.country",
        "builtin.tw.country",
        "builtin.us.country",
        "builtin.category.news",
        "builtin.category.entertainment",
        "builtin.category.movies",
        "builtin.category.music",
        "builtin.category.kids",
        "builtin.category.documentary",
        "builtin.category.weather",
        "builtin.category.education",
        "builtin.global.free-tv",
        "builtin.global.legal-free",
        "builtin.global.public-cast",
        "builtin.global.iptv-org-index"
    };

    public static String sourceId(int feedIndex) {
        if (feedIndex < 0 || feedIndex >= SOURCE_IDS.length || feedIndex >= FEEDS.length) return "";
        return SOURCE_IDS[feedIndex];
    }

    static {
        if (SOURCE_IDS.length != FEEDS.length
                || FEEDS.length <= CHINESE_REGION_FEED_COUNT
                || CHINESE_REGION_FEED_COUNT <= MAINLAND_FEED_COUNT
                || MIXED_MAINLAND_FEED_INDEX >= MAINLAND_FEED_COUNT
                || !FEEDS[MIXED_MAINLAND_FEED_INDEX].contains("/cs3306/IPTV-Sources/"))
            throw new IllegalStateException("Invalid China-first feed boundaries");
    }

    public static boolean isMixedMainlandFeed(int index) {
        return index == MIXED_MAINLAND_FEED_INDEX;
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
