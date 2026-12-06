package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/** Provider-specific identity linking a source record to one canonical work. */
@Entity(tableName="vod_catalog_source_items",
        primaryKeys={"catalogId","sourceId","sourceItemId"},
        foreignKeys={
                @ForeignKey(entity=VodCatalogItemEntity.class,parentColumns={"catalogId"},
                        childColumns={"catalogId"},onDelete=ForeignKey.CASCADE),
                @ForeignKey(entity=VodSourceEntity.class,parentColumns={"sourceId"},
                        childColumns={"sourceId"},onDelete=ForeignKey.CASCADE)
        },
        indices={@Index(value={"sourceId","sourceItemId"}),
                @Index(value={"catalogId"})})
public class VodCatalogSourceItemEntity {
    @NonNull public String catalogId;
    @NonNull public String sourceId;
    @NonNull public String sourceItemId;
    @NonNull public String sourceTitle;
    public long lastSeenAtMillis;

    public VodCatalogSourceItemEntity(@NonNull String catalogId,@NonNull String sourceId,
            @NonNull String sourceItemId,@NonNull String sourceTitle,long lastSeenAtMillis) {
        this.catalogId=catalogId; this.sourceId=sourceId; this.sourceItemId=sourceItemId;
        this.sourceTitle=sourceTitle; this.lastSeenAtMillis=lastSeenAtMillis;
    }
}
