package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ColumnInfo;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.Ignore;

@Entity(tableName = "backup_sources",
    primaryKeys = {"channelId", "url"},
    foreignKeys = @ForeignKey(entity = ChannelEntity.class,
        parentColumns = "id", childColumns = "channelId",
        onDelete = ForeignKey.CASCADE),
    indices = {@Index("channelId"), @Index(value = {"channelId", "priority"})})
public class BackupSourceEntity {
    @NonNull public String channelId;
    @NonNull public String url;
    public int priority;
    @NonNull public String scopesJson;
    @NonNull @ColumnInfo(defaultValue = "''") public String catchup;
    @NonNull @ColumnInfo(defaultValue = "''") public String catchupSource;
    @NonNull @ColumnInfo(defaultValue = "''") public String catchupDays;
    @NonNull @ColumnInfo(defaultValue = "''") public String catchupCorrection;
    @NonNull @ColumnInfo(defaultValue = "''") public String playlistSourceId;

    @Ignore
    public BackupSourceEntity(@NonNull String channelId, @NonNull String url,
            int priority, @NonNull String scopesJson) {
        this(channelId, url, priority, scopesJson, "", "", "", "");
    }

    @Ignore
    public BackupSourceEntity(@NonNull String channelId, @NonNull String url,
            int priority, @NonNull String scopesJson, @NonNull String catchup,
            @NonNull String catchupSource, @NonNull String catchupDays) {
        this(channelId,url,priority,scopesJson,catchup,catchupSource,catchupDays,"","");
    }

    @Ignore
    public BackupSourceEntity(@NonNull String channelId, @NonNull String url,
            int priority, @NonNull String scopesJson, @NonNull String catchup,
            @NonNull String catchupSource, @NonNull String catchupDays,
            @NonNull String playlistSourceId) {
        this(channelId,url,priority,scopesJson,catchup,catchupSource,catchupDays,"",playlistSourceId);
    }

    public BackupSourceEntity(@NonNull String channelId, @NonNull String url,
            int priority, @NonNull String scopesJson, @NonNull String catchup,
            @NonNull String catchupSource, @NonNull String catchupDays,
            @NonNull String catchupCorrection, @NonNull String playlistSourceId) {
        this.channelId = channelId;
        this.url = url;
        this.priority = priority;
        this.scopesJson = scopesJson;
        this.catchup = catchup;
        this.catchupSource = catchupSource;
        this.catchupDays = catchupDays;
        this.catchupCorrection = catchupCorrection;
        this.playlistSourceId = playlistSourceId;
    }
}
