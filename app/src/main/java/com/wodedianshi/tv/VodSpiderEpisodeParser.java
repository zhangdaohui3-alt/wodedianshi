package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Parses Spider vod_play_from/vod_play_url while preserving opaque episode IDs. */
public final class VodSpiderEpisodeParser {
    /** Keep Spider play lines aligned with the shared 128-route VOD pool limit. */
    static final int MAX_LINES = 128;
    public static final class Episode {
        public final String name;
        public final String id;
        Episode(String name, String id) { this.name=name; this.id=id; }
    }
    public static final class Line {
        public final String name;
        public final List<Episode> episodes;
        Line(String name, List<Episode> episodes) {
            this.name=name; this.episodes=Collections.unmodifiableList(episodes);
        }
    }
    private VodSpiderEpisodeParser() {}

    public static List<Line> parse(String playFrom, String playUrl) {
        String[] urls = split(playUrl, "\\$\\$\\$");
        String[] names = split(playFrom, "\\$\\$\\$");
        ArrayList<Line> result = new ArrayList<>();
        for (int line=0; line<urls.length && line<MAX_LINES; line++) {
            String raw = urls[line].trim();
            if (raw.isEmpty()) continue;
            String name = line<names.length && !names[line].trim().isEmpty()
                    ? names[line].trim() : "线路 " + (line+1);
            ArrayList<Episode> episodes = new ArrayList<>();
            String[] entries = raw.split("#");
            for (int i=0; i<entries.length && i<500; i++) {
                String entry=entries[i].trim();
                if (entry.isEmpty() || entry.length()>8192 || hasControls(entry)) continue;
                int split=entry.indexOf('$');
                String episodeName=split<0?"正片":entry.substring(0,split).trim();
                String episodeId=split<0?entry:entry.substring(split+1).trim();
                if (episodeName.isEmpty()) episodeName="第"+(i+1)+"集";
                if (episodeId.isEmpty() || episodeId.length()>4096 || hasControls(episodeId)) continue;
                episodes.add(new Episode(episodeName,episodeId));
            }
            if (!episodes.isEmpty()) result.add(new Line(name,episodes));
        }
        return Collections.unmodifiableList(result);
    }

    private static String[] split(String value,String regex) {
        return value==null||value.trim().isEmpty()?new String[0]:value.split(regex,-1);
    }
    private static boolean hasControls(String value) {
        for(int i=0;i<value.length();i++) if(Character.isISOControl(value.charAt(i))) return true;
        return false;
    }
}
