package com.wodedianshi.tv;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Parses the common MacCMS/TVBox playback representation into explicit
 * source lines and episodes. It never resolves, executes, or rewrites URLs.
 */
public final class VodPlaybackSourceParser {
    private static final int MAX_LINES = 32;
    private static final int MAX_EPISODES_PER_LINE = 500;

    public static final class Episode {
        public final String name;
        public final String url;

        Episode(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    public static final class PlaySource {
        public final String name;
        public final List<Episode> episodes;

        PlaySource(String name, List<Episode> episodes) {
            this.name = name;
            this.episodes = Collections.unmodifiableList(episodes);
        }
    }

    public static final class Result {
        public final List<PlaySource> sources;
        public final int rejectedEpisodes;

        Result(List<PlaySource> sources, int rejectedEpisodes) {
            this.sources = Collections.unmodifiableList(sources);
            this.rejectedEpisodes = rejectedEpisodes;
        }

        public int episodeCount() {
            int count = 0;
            for (PlaySource source : sources) count += source.episodes.size();
            return count;
        }
    }

    private VodPlaybackSourceParser() {}

    /**
     * MacCMS convention: playFrom and playUrl use $$$ between lines;
     * playUrl uses # between episodes and $ between episode title and URL.
     */
    public static Result parse(String playFrom, String playUrl) {
        String[] urls = split(playUrl, "\\$\\$\\$");
        String[] names = split(playFrom, "\\$\\$\\$");
        ArrayList<PlaySource> sources = new ArrayList<>();
        int rejected = 0;
        int lineCount = Math.min(Math.min(urls.length, MAX_LINES), MAX_LINES);
        for (int line = 0; line < lineCount; line++) {
            String rawLine = urls[line].trim();
            if (rawLine.isEmpty()) continue;
            String sourceName = line < names.length ? names[line].trim() : "";
            if (sourceName.isEmpty()) sourceName = "线路 " + (line + 1);
            ArrayList<Episode> episodes = new ArrayList<>();
            String[] entries = rawLine.split("#");
            int limit = Math.min(entries.length, MAX_EPISODES_PER_LINE);
            for (int i = 0; i < limit; i++) {
                String entry = entries[i].trim();
                int separator = entry.indexOf('
            }
            if (!episodes.isEmpty()) sources.add(new PlaySource(sourceName, episodes));
        }
        return new Result(sources, rejected);
    }

    private static String[] split(String value, String regex) {
        if (value == null || value.trim().isEmpty()) return new String[0];
        return value.split(regex, -1);
    }

    private static boolean isSafeHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
);
                String episodeName;
                String address;
                if (separator < 0) {
                    // Some CMS feeds expose a direct media URL instead of the
                    // usual "episode name$url" pair. Keep it playable rather
                    // than dropping the whole title at catalogue time.
                    episodeName = "正片";
                    address = entry;
                } else {
                    episodeName = entry.substring(0, separator).trim();
                    address = entry.substring(separator + 1).trim();
                    if (episodeName.isEmpty()) episodeName = "第" + (i + 1) + "集";
                }
                if (!isSafeHttpUrl(address)) {
                    rejected++;
                    continue;
                }
                episodes.add(new Episode(episodeName, address));
            }
            if (!episodes.isEmpty()) sources.add(new PlaySource(sourceName, episodes));
        }
        return new Result(sources, rejected);
    }

    private static String[] split(String value, String regex) {
        if (value == null || value.trim().isEmpty()) return new String[0];
        return value.split(regex, -1);
    }

    private static boolean isSafeHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
