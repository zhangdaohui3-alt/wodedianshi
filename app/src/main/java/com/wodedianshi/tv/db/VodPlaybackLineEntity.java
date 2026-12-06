package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** One playback route offered by one source for one canonical work. */
@Entity(tableName="vod_playback_lines",
        foreignKeys={
                @ForeignKey(entity=VodCatalogItemEntity.class,parentColumns={"catalogId"},
                        childColumns={"catalogId"},onDelete=ForeignKey.CASCADE),
                @ForeignKey(entity=VodSourceEntity.class,parentColumns={"sourceId"},
                        childColumns={"sourceId"},onDelete=ForeignKey.CASCADE)
        },
        indices={@Index(value={"catalogId","lineOrder"}),
                @Index(value={"sourceId","sourceItemId"})})
public class VodPlaybackLineEntity {
    @PrimaryKey @NonNull public String lineId;
    @NonNull public String catalogId;
    @NonNull public String sourceId;
    @NonNull public String sourceItemId;
    @NonNull public String lineName;
    public int lineOrder;
    public long updatedAtMillis;

    public VodPlaybackLineEntity(@NonNull String lineId,@NonNull String catalogId,
            @NonNull String sourceId,@NonNull String sourceItemId,@NonNull String lineName,
            int lineOrder,long updatedAtMillis) {
        this.lineId=lineId; this.catalogId=catalogId; this.sourceId=sourceId;
        this.sourceItemId=sourceItemId; this.lineName=lineName; this.lineOrder=lineOrder;
        this.updatedAtMillis=updatedAtMillis;
    }
}
