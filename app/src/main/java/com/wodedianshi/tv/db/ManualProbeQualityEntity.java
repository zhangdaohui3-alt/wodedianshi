package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;

/** Private manual-round quality, independent of processed-opportunity state.
 * Null score means unknown; null streak means no recorded failures. */
@Entity(tableName="manual_probe_quality",primaryKeys={"owner","sourceKey"})
public final class ManualProbeQualityEntity {
    @NonNull public String owner;
    @NonNull public String sourceKey;
    public Integer score;
    public Integer failureStreak;
    // HLS master-playlist rendition dimensions observed during a successful preflight.
    public Integer width;
    public Integer height;
    @androidx.room.ColumnInfo(defaultValue="0") public long resolutionObservedAt;
    // Only a Media3 video-size callback may set this flag; HLS preflight stays false.
    @androidx.room.ColumnInfo(defaultValue="0") public boolean playbackVerified;
    // Only the active player video-size callback sets this flag.
    @androidx.room.ColumnInfo(defaultValue="0") public boolean playbackVerified;
    // Zero means unknown age, not expired evidence.
    @androidx.room.ColumnInfo(defaultValue="0") public long observedAt;
    @androidx.room.Ignore
    public ManualProbeQualityEntity(@NonNull String owner,@NonNull String sourceKey,
            Integer score,Integer failureStreak,long observedAt){
        this(owner,sourceKey,score,failureStreak,observedAt,null,null,0L,false);
    }
    @androidx.room.Ignore
    public ManualProbeQualityEntity(@NonNull String owner,@NonNull String sourceKey,
            Integer score,Integer failureStreak,long observedAt,Integer width,Integer height,long resolutionObservedAt){
        this(owner,sourceKey,score,failureStreak,observedAt,width,height,resolutionObservedAt,false);
    }
    public ManualProbeQualityEntity(@NonNull String owner,@NonNull String sourceKey,
            Integer score,Integer failureStreak,long observedAt,Integer width,Integer height,
            long resolutionObservedAt,boolean playbackVerified){
        this.owner=owner;this.sourceKey=sourceKey;this.score=score;this.failureStreak=failureStreak;
        this.observedAt=observedAt;this.width=width;this.height=height;
        this.resolutionObservedAt=resolutionObservedAt;this.playbackVerified=playbackVerified;
    }
    @androidx.room.Ignore
    public ManualProbeQualityEntity(@NonNull String owner,@NonNull String sourceKey,
            Integer score,Integer failureStreak){
        this(owner,sourceKey,score,failureStreak,0L);
    }
}
