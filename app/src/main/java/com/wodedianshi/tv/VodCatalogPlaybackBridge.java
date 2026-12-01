package com.wodedianshi.tv;

import com.wodedianshi.tv.db.VodCatalogItemEntity;
import com.wodedianshi.tv.db.VodPlaybackEpisodeEntity;
import com.wodedianshi.tv.db.VodPlaybackLineEntity;
import java.net.URI;

/**
 * Converts a persisted catalogue route into a request for MainActivity's
 * existing Media3 -> LibVLC playback session. It does not create a player.
 */
public final class VodCatalogPlaybackBridge {
    public static final class PlaybackRequest {
        public final String catalogId,title,poster,sourceId,sourceItemId;
        public final String lineId,lineName,episodeId,episodeName,playbackUrl;

        private PlaybackRequest(VodCatalogItemEntity item,VodPlaybackLineEntity line,
                VodPlaybackEpisodeEntity episode) {
            catalogId=item.catalogId; title=item.title; poster=item.poster;
            sourceId=line.sourceId; sourceItemId=line.sourceItemId;
            lineId=line.lineId; lineName=line.lineName;
            episodeId=episode.episodeId; episodeName=episode.episodeName;
            playbackUrl=episode.playbackUrl;
        }
    }

    private VodCatalogPlaybackBridge() {}

    public static PlaybackRequest create(VodCatalogItemEntity item,VodPlaybackLineEntity line,
            VodPlaybackEpisodeEntity episode) {
        if(item==null||line==null||episode==null) return null;
        if(empty(item.catalogId)||empty(item.title)||empty(line.lineId)
                ||empty(line.sourceId)||empty(line.sourceItemId)
                ||!line.lineId.equals(episode.lineId)||empty(episode.episodeId)
                ||!isSafePlaybackUrl(episode.playbackUrl)) return null;
        return new PlaybackRequest(item,line,episode);
    }

    private static boolean isSafePlaybackUrl(String raw) {
        try {
            URI uri=URI.create(raw==null?"":raw.trim());
            String scheme=uri.getScheme();
            return uri.getHost()!=null&&uri.getUserInfo()==null
                    &&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));
        } catch(RuntimeException invalid) { return false; }
    }

    private static boolean empty(String value) { return value==null||value.trim().isEmpty(); }
}
