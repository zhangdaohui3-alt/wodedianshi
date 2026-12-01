package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Canonical cross-source VOD work; provider IDs live in the source-link table. */
@Entity(tableName="vod_catalog_items", indices={
        @Index(value={"normalizedTitle","releaseYear"}),
        @Index(value={"mediaType","releaseYear"}),
        @Index(value={"lastSeenAtMillis"})
})
public class VodCatalogItemEntity {
    @PrimaryKey @NonNull public String catalogId;
    @NonNull public String title;
    @NonNull public String normalizedTitle;
    @NonNull public String mediaType;
    public int releaseYear;
    @NonNull public String poster;
    @NonNull public String remarks;
    @NonNull public String area;
    @NonNull public String category;
    @NonNull public String content;
    public long firstSeenAtMillis;
    public long lastSeenAtMillis;

    public VodCatalogItemEntity(@NonNull String catalogId,@NonNull String title,
            @NonNull String normalizedTitle,@NonNull String mediaType,int releaseYear,
            @NonNull String poster,@NonNull String remarks,@NonNull String area,
            @NonNull String category,@NonNull String content,long firstSeenAtMillis,
            long lastSeenAtMillis) {
        this.catalogId=catalogId; this.title=title; this.normalizedTitle=normalizedTitle;
        this.mediaType=mediaType; this.releaseYear=releaseYear; this.poster=poster;
        this.remarks=remarks; this.area=area; this.category=category; this.content=content;
        this.firstSeenAtMillis=firstSeenAtMillis; this.lastSeenAtMillis=lastSeenAtMillis;
    }
}
