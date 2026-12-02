package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ColumnInfo;
import androidx.room.Index;
import androidx.room.Ignore;

/**
 * Canonical programme row shared by all EPG providers.
 * The natural key deliberately excludes provider IDs so feeds can enrich one
 * programme without duplicating the visible timeline.
 */
@Entity(tableName = "epg_programmes",
    primaryKeys = {"channelId", "startMillis", "titleKey"},
    indices = {
        @Index(value = {"channelId", "startMillis", "endMillis"}),
        @Index(value = {"endMillis"})
    })
public class EpgProgrammeEntity {
    @NonNull public String channelId;
    public long startMillis;
    @NonNull public String titleKey;
    @NonNull public String title;
    @NonNull public String description;
    public long endMillis;
    public long updatedAtMillis;
    /** Rows predating source ownership remain protected as legacy catalogue data. */
    @ColumnInfo(defaultValue = "1") public boolean legacyOwned;

    @Ignore
    public EpgProgrammeEntity(@NonNull String channelId, long startMillis,
            @NonNull String titleKey, @NonNull String title,
            @NonNull String description, long endMillis, long updatedAtMillis) {
        this(channelId, startMillis, titleKey, title, description, endMillis,
                updatedAtMillis, true);
    }

    public EpgProgrammeEntity(@NonNull String channelId, long startMillis,
            @NonNull String titleKey, @NonNull String title,
            @NonNull String description, long endMillis, long updatedAtMillis,
            boolean legacyOwned) {
        this.channelId = channelId;
        this.startMillis = startMillis;
        this.titleKey = titleKey;
        this.title = title;
        this.description = description;
        this.endMillis = endMillis;
        this.updatedAtMillis = updatedAtMillis;
        this.legacyOwned = legacyOwned;
    }
}
