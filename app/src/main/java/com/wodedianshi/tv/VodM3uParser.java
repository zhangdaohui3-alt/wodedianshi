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
        PlaylistParser.parseEach(playlist, 20000, entry -> {
            if (result.size() >= maxItems || entry == null || entry.url == null) return;
            String title = entry.name == null ? "" : entry.name.trim();
            String url = entry.url.trim();
            String group = entry.group == null ? "" : entry.group.trim();
            if (title.isEmpty() || !SourceSelectionPolicy.isHttpUrl(url) || isLiveGroup(group)) return;
            String searchable = normalize(title + " " + group);
            if (!searchable.contains(needle)) return;
            if (!isVODGroup(group) && !normalize(title).contains(needle)) return;
            String key = url.toLowerCase(Locale.ROOT);
            if (!urls.add(key)) return;
            result.add(new Item(title, url, group));
        });
        return result;
    }

    /** Lists only explicitly grouped VOD entries; ambiguous/live M3U entries stay out. */
    public static List<Item> browse(String playlist, int maxItems) {
        if (playlist == null || playlist.trim().isEmpty() || maxItems <= 0)
            return java.util.Collections.emptyList();
        final ArrayList<Item> result = new ArrayList<>();
        final HashSet<String> urls = new HashSet<>();
        PlaylistParser.parseEach(playlist, 20000, entry -> {
            if (result.size() >= maxItems || entry == null || entry.url == null) return;
            String title = entry.name == null ? "" : entry.name.trim();
            String url = entry.url.trim();
            String group = entry.group == null ? "" : entry.group.trim();
            if (title.isEmpty() || !SourceSelectionPolicy.isHttpUrl(url)
                    || isLiveGroup(group) || !isVODGroup(group)) return;
            String key = url.toLowerCase(Locale.ROOT);
            if (!urls.add(key)) return;
            result.add(new Item(title, url, group));
        });
        return result;
    }

    private static boolean isLiveGroup(String group) {
        String value = normalize(group);
        return value.contains("直播") || value.contains("live") || value.contains("新闻")
                || value.contains("卫视") || value.contains("体育频道") || value.contains("地方台");
    }

    private static boolean isVODGroup(String group) {
        String value = normalize(group);
        return value.contains("movie") || value.contains("film") || value.contains("vod")
                || value.contains("电影") || value.contains("电视剧") || value.contains("剧集")
                || value.contains("动漫") || value.contains("综艺") || value.contains("纪录片");
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
    }
}
