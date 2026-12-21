package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** Bounded adapter from ordinary M3U entries to searchable VOD catalogue records. */
public final class VodM3uParser {
    private VodM3uParser() {}

    public static final class Item {
        public final String title;
        public final String url;
        public final String category;
        Item(String title, String url, String category) {
            this.title = title;
            this.url = url;
            this.category = category;
        }
    }

    public static List<Item> parse(String playlist, String query, int maxItems) {
        if (playlist == null || playlist.trim().isEmpty() || maxItems <= 0)
            return java.util.Collections.emptyList();
        final String needle = normalize(query);
        if (needle.isEmpty()) return java.util.Collections.emptyList();
        final ArrayList<Item> result = new ArrayList<>();
        final HashSet<String> urls = new HashSet<>();
        // The HTTP reader already caps a playlist at 2 MiB. Allow a larger but still
        // bounded entry scan so a matching film near the end is not silently missed.
        PlaylistParser.parseEach(playlist, 100000, entry -> {
            if (result.size() >= maxItems || entry == null || entry.url == null) return;
            String title = entry.name == null ? "" : entry.name.trim();
            String url = entry.url.trim();
            String group = entry.group == null ? "" : entry.group.trim();
            if (title.isEmpty() || !SourceSelectionPolicy.isHttpUrl(url) || isLiveGroup(group)
                    || isBroadcastChannel(entry)) return;
            String searchable = normalize(title + " " + group);
            if (!searchable.contains(needle)) return;
            if (!isVODGroup(group) && !normalize(title).contains(needle)) return;
            String key = url.toLowerCase(Locale.ROOT);
            if (!urls.add(key)) return;
            result.add(new Item(title, url, group));
        });
        return result;
    }

    /** Lists the first page of explicitly grouped VOD entries. */
    public static List<Item> browse(String playlist, int maxItems) {
        return browse(playlist, "", 0, maxItems);
    }

    /**
     * Browses an M3U VOD group locally. offset is applied after validation,
     * category filtering and URL de-duplication; no remote paging is implied.
     */
    public static List<Item> browse(String playlist, String category, int offset, int maxItems) {
        if (playlist == null || playlist.trim().isEmpty() || maxItems <= 0 || offset < 0)
            return java.util.Collections.emptyList();
        final ArrayList<Item> result = new ArrayList<>();
        final HashSet<String> urls = new HashSet<>();
        final int[] matched = {0};
        PlaylistParser.parseEach(playlist, 100000, entry -> {
            if (result.size() >= maxItems || entry == null || entry.url == null) return;
            String title = entry.name == null ? "" : entry.name.trim();
            String url = entry.url.trim();
            String group = entry.group == null ? "" : entry.group.trim();
            if (title.isEmpty() || !SourceSelectionPolicy.isHttpUrl(url)
                    || isLiveGroup(group) || isBroadcastChannel(entry) || !isVODGroup(group)
                    || !matchesBrowseCategory(group, category)) return;
            String key = url.toLowerCase(Locale.ROOT);
            if (!urls.add(key)) return;
            if (matched[0]++ < offset) return;
            result.add(new Item(title, url, group));
        });
        return result;
    }

    private static boolean matchesBrowseCategory(String group, String category) {
        String requested = normalize(category);
        if (requested.isEmpty() || requested.contains("我的影视源")) return true;
        String actual = normalize(group);
        if (requested.contains("电影") || requested.contains("movie") || requested.contains("film"))
            return actual.contains("电影") || actual.contains("movie") || actual.contains("film")
                    || actual.contains("cinema") || isExplicitMovieGenre(actual);
        if (requested.contains("电视剧") || requested.contains("剧集") || requested.contains("tv"))
            return actual.contains("电视剧") || actual.contains("剧集") || actual.contains("tvseries")
                    || actual.contains("television") || actual.contains("series")
                    || actual.contains("drama") || actual.contains("连续剧");
        if (requested.contains("综艺") || requested.contains("variety"))
            return actual.contains("综艺") || actual.contains("variety")
                    || actual.contains("reality") || actual.contains("talkshow");
        if (requested.contains("纪录片") || requested.contains("documentary"))
            return actual.contains("纪录片") || actual.contains("documentary") || actual.contains("docu");
        if (requested.contains("动漫") || requested.contains("动画") || requested.contains("anime"))
            return actual.contains("动漫") || actual.contains("动画") || actual.contains("anime")
                    || actual.contains("animation") || actual.contains("cartoon");
        // Genre filters are provider-specific; do not guess and discard valid entries.
        return true;
    }

    private static boolean isExplicitMovieGenre(String value) {
        String normalized = normalize(value);
        String[] genres = {"动作", "喜剧", "科幻", "悬疑", "恐怖", "爱情", "战争", "犯罪",
                "冒险", "奇幻", "家庭", "青春", "历史", "武侠", "动画", "短片",
                "剧情", "灾难", "惊悚", "传记", "歌舞", "西部", "action", "comedy",
                "scifi", "sciencefiction", "mystery", "horror", "romance", "war", "crime",
                "adventure", "fantasy", "family", "history", "thriller", "western"};
        for (String genre : genres) {
            if (normalized.equals(genre) || normalized.equals(genre + "片")
                    || normalized.equals(genre + "电影")) return true;
        }
        return normalized.contains("动作片") || normalized.contains("喜剧片")
                || normalized.contains("科幻片") || normalized.contains("悬疑片")
                || normalized.contains("恐怖片") || normalized.contains("爱情片")
                || normalized.contains("战争片") || normalized.contains("犯罪片")
                || normalized.contains("冒险片") || normalized.contains("奇幻片")
                || normalized.contains("家庭片") || normalized.contains("青春片")
                || normalized.contains("历史片") || normalized.contains("武侠片")
                || normalized.contains("动画片") || normalized.contains("短片");
    }

    /**
     * IPTV channel playlists commonly label 24/7 movie channels as "Movies".
     * A tvg-id is an EPG channel identity, so it must not become a film record.
     */
    private static boolean isBroadcastChannel(PlaylistParser.ChannelSource entry) {
        return entry != null && entry.tvgId != null && !entry.tvgId.trim().isEmpty();
    }

    private static boolean isLiveGroup(String group) {
        String value = normalize(group);
        return value.contains("直播") || value.contains("live") || value.contains("新闻")
                || value.contains("卫视") || value.contains("体育频道") || value.contains("地方台");
    }

    private static boolean isVODGroup(String group) {
        String value = normalize(group);
        return value.contains("movie") || value.contains("film") || value.contains("cinema")
                || value.contains("vod") || value.contains("电影") || value.contains("电视剧")
                || value.contains("剧集") || value.contains("连续剧") || value.contains("国产剧")
                || value.contains("港台剧") || value.contains("欧美剧") || value.contains("日韩剧")
                || value.contains("tvseries") || value.contains("television") || value.contains("series")
                || value.contains("drama") || value.contains("anime") || value.contains("animation")
                || value.contains("cartoon") || value.contains("综艺") || value.contains("variety")
                || value.contains("reality") || value.contains("talkshow")
                || value.contains("动漫") || value.contains("纪录片") || value.contains("documentary")
                || value.contains("docu") || isExplicitMovieGenre(value);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
    }
}
