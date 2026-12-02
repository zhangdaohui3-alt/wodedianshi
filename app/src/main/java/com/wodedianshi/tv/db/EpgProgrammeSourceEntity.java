package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/** Records that one configured EPG source currently contributes a programme row. */
@Entity(tableName = "epg_programme_sources",
    primaryKeys = {"sourceId", "channelId", "startMillis", "titleKey"},
    foreignKeys = {
        @ForeignKey(entity = EpgSourceEntity.class,
            parentColumns = {"sourceId"}, childColumns = {"sourceId"},
            onDelete = ForeignKey.CASCADE),
        @ForeignKey(entity = EpgProgrammeEntity.class,
            parentColumns = {"channelId", "startMillis", "titleKey"},
            childColumns = {"channelId", "startMillis", "titleKey"},
            onDelete = ForeignKey.CASCADE)
    },
    indices = {
        @Index(value = {"channelId", "startMillis", "titleKey"}),
        @Index(value = {"sourceId"})
    })
public class EpgProgrammeSourceEntity {
    @NonNull public String sourceId;
    @NonNull public String channelId;
    public long startMillis;
    @NonNull public String titleKey;

    public EpgProgrammeSourceEntity(@NonNull String sourceId, @NonNull String channelId,
            long startMillis, @NonNull String titleKey) {
        this.sourceId = sourceId;
        this.channelId = channelId;
        this.startMillis = startMillis;
        this.titleKey = titleKey;
    }
}
