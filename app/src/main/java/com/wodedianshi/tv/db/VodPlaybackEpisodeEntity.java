package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Episode URL is kept private in the local database and is never exported by this entity. */
@Entity(tableName="vod_playback_episodes",
        foreignKeys=@ForeignKey(entity=VodPlaybackLineEntity.class,parentColumns={"lineId"},
                childColumns={"lineId"},onDelete=ForeignKey.CASCADE),
        indices={@Index(value={"lineId","episodeOrder"})})
public class VodPlaybackEpisodeEntity {
    @PrimaryKey @NonNull public String episodeId;
    @NonNull public String lineId;
    @NonNull public String episodeName;
    @NonNull public String playbackUrl;
    public int episodeOrder;
    public long updatedAtMillis;

    public VodPlaybackEpisodeEntity(@NonNull String episodeId,@NonNull String lineId,
            @NonNull String episodeName,@NonNull String playbackUrl,int episodeOrder,
            long updatedAtMillis) {
        this.episodeId=episodeId; this.lineId=lineId; this.episodeName=episodeName;
        this.playbackUrl=playbackUrl; this.episodeOrder=episodeOrder;
        this.updatedAtMillis=updatedAtMillis;
    }
}
