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
    public static final int MAINLAND_FEED_COUNT = 11;
    public static final int CHINESE_REGION_FEED_COUNT = 14;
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
        // Dedicated Migu live-TV discovery feed; every candidate still requires probing.
        "https://develop202.github.io/migu_video/interface.txt",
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


    // Explicit URL-to-ID bindings survive feed reordering and URL-independent identity.
    // A URL edit is a source-definition change and must receive a deliberate stable ID.
    private static final String[][] SOURCE_BINDINGS = {
        {"https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_cctv.m3u8", "builtin.cn.cctv"},
        {"https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_cctv_status.m3u8", "builtin.cn.cctv-status"},
        {"https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_province.m3u8", "builtin.cn.province"},
        {"https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_province_status.m3u8", "builtin.cn.province-status"},
        {"https://raw.githubusercontent.com/cs3306/IPTV-Sources/main/data/output/iptv_collection.m3u", "builtin.cn.community-collection"},
        {"https://raw.githubusercontent.com/iptv-org/iptv/master/streams/cn.m3u", "builtin.cn.iptv-org"},
        {"https://iptv-org.github.io/iptv/countries/cn.m3u", "builtin.cn.country"},
        {"https://iptv-org.github.io/iptv/languages/zho.m3u", "builtin.zh.language"},
        {"https://raw.githubusercontent.com/Guovin/iptv-api/gd/output/result.m3u", "builtin.cn.guovin"},
        {"https://live.zbds.top/tv/iptv4.m3u", "builtin.cn.zbds"},
        {"https://develop202.github.io/migu_video/interface.txt", "builtin.cn.migu"},
        {"https://iptv-org.github.io/iptv/countries/hk.m3u", "builtin.hk.country"},
        {"https://iptv-org.github.io/iptv/countries/mo.m3u", "builtin.mo.country"},
        {"https://iptv-org.github.io/iptv/countries/tw.m3u", "builtin.tw.country"},
        {"https://iptv-org.github.io/iptv/countries/us.m3u", "builtin.us.country"},
        {"https://iptv-org.github.io/iptv/categories/news.m3u", "builtin.category.news"},
        {"https://iptv-org.github.io/iptv/categories/entertainment.m3u", "builtin.category.entertainment"},
        {"https://iptv-org.github.io/iptv/categories/movies.m3u", "builtin.category.movies"},
        {"https://iptv-org.github.io/iptv/categories/music.m3u", "builtin.category.music"},
        {"https://iptv-org.github.io/iptv/categories/kids.m3u", "builtin.category.kids"},
        {"https://iptv-org.github.io/iptv/categories/documentary.m3u", "builtin.category.documentary"},
        {"https://iptv-org.github.io/iptv/categories/weather.m3u", "builtin.category.weather"},
        {"https://iptv-org.github.io/iptv/categories/education.m3u", "builtin.category.education"},
        {"https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8", "builtin.global.free-tv"},
        {"https://biskyt.github.io/legalFreeIPTVplaylist/live.m3u", "builtin.global.legal-free"},
        {"https://raw.githubusercontent.com/freecasthub/public-iptv/main/playlist.m3u", "builtin.global.public-cast"},
        {"https://iptv-org.github.io/iptv/index.m3u", "builtin.global.iptv-org-index"}
    };

    public static String sourceId(String feedUrl) {
        if (feedUrl == null || feedUrl.trim().isEmpty()) return "";
        for (String[] binding : SOURCE_BINDINGS) {
            if (binding[0].equals(feedUrl.trim())) return binding[1];
        }
        return "";
    }

    public static String sourceId(int feedIndex) {
        return feedIndex < 0 || feedIndex >= FEEDS.length ? "" : sourceId(FEEDS[feedIndex]);
    }

    static {
        java.util.HashSet<String> sourceIds = new java.util.HashSet<>();
        for (String feed : FEEDS) {
            String sourceId = sourceId(feed);
            if (sourceId.isEmpty() || !sourceIds.add(sourceId))
                throw new IllegalStateException("Missing or duplicate stable playlist source identity");
        }
        if (sourceIds.size() != SOURCE_BINDINGS.length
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
