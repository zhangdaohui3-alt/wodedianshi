package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ColumnInfo;
import androidx.room.Ignore;
import androidx.room.ForeignKey;
import androidx.room.Index;

/** Provider-scoped programme identity; one provider can never overwrite another. */
@Entity(tableName = "epg_provider_programme_ids",
    primaryKeys = {"providerId", "channelId", "startMillis", "titleKey"},
    foreignKeys = @ForeignKey(
        entity = EpgProgrammeEntity.class,
        parentColumns = {"channelId", "startMillis", "titleKey"},
        childColumns = {"channelId", "startMillis", "titleKey"},
        onDelete = ForeignKey.CASCADE),
    indices = {
        @Index(value = {"channelId", "startMillis", "titleKey"}),
        @Index(value = {"providerId", "programmeId"})
    })
public class EpgProviderProgrammeIdEntity {
    @NonNull public String providerId;
    @NonNull public String channelId;
    public long startMillis;
    @NonNull public String titleKey;
    @NonNull public String programmeId;
    @ColumnInfo(defaultValue = "1") public boolean legacyOwned;

    @Ignore
    public EpgProviderProgrammeIdEntity(@NonNull String providerId,
            @NonNull String channelId, long startMillis,
            @NonNull String titleKey, @NonNull String programmeId) {
        this(providerId, channelId, startMillis, titleKey, programmeId, true);
    }

    public EpgProviderProgrammeIdEntity(@NonNull String providerId,
            @NonNull String channelId, long startMillis,
            @NonNull String titleKey, @NonNull String programmeId, boolean legacyOwned) {
        this.providerId = providerId;
        this.channelId = channelId;
        this.startMillis = startMillis;
        this.titleKey = titleKey;
        this.programmeId = programmeId;
        this.legacyOwned = legacyOwned;
    }
}
