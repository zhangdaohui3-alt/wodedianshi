package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/** Associates one provider programme identity with every configured feed that supplies it. */
@Entity(tableName = "epg_provider_programme_id_sources",
    primaryKeys = {"sourceId", "providerId", "channelId", "startMillis", "titleKey"},
    foreignKeys = {
        @ForeignKey(entity = EpgSourceEntity.class,
            parentColumns = {"sourceId"}, childColumns = {"sourceId"},
            onDelete = ForeignKey.CASCADE),
        @ForeignKey(entity = EpgProviderProgrammeIdEntity.class,
            parentColumns = {"providerId", "channelId", "startMillis", "titleKey"},
            childColumns = {"providerId", "channelId", "startMillis", "titleKey"},
            onDelete = ForeignKey.CASCADE)
    },
    indices = {
        @Index(value = {"providerId", "channelId", "startMillis", "titleKey"}),
        @Index(value = {"sourceId"})
    })
public class EpgProviderProgrammeIdSourceEntity {
    @NonNull public String sourceId;
    @NonNull public String providerId;
    @NonNull public String channelId;
    public long startMillis;
    @NonNull public String titleKey;
    @NonNull public String programmeId;

    public EpgProviderProgrammeIdSourceEntity(@NonNull String sourceId,
            @NonNull String providerId, @NonNull String channelId,
            long startMillis, @NonNull String titleKey, @NonNull String programmeId) {
        this.sourceId = sourceId;
        this.providerId = providerId;
        this.channelId = channelId;
        this.startMillis = startMillis;
        this.titleKey = titleKey;
        this.programmeId = programmeId;
    }
}
