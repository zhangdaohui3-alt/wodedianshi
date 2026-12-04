package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;

/** Explicit per-channel replay capability; never inferred from EPG availability. */
@Entity(tableName = "replay_provider_capabilities",
    primaryKeys = {"providerId", "channelId"},
    indices = {@Index(value = {"enabled", "priority"})})
public class ReplayProviderCapabilityEntity {
    @NonNull public String providerId;
    @NonNull public String channelId;
    @NonNull @androidx.room.ColumnInfo(defaultValue = "''") public String playlistSourceId;
    @NonNull public String resolverId;
    public long retentionMillis;
    public boolean enabled;
    public int priority;
    public long updatedAtMillis;

    @androidx.room.Ignore
    public ReplayProviderCapabilityEntity(@NonNull String providerId,
            @NonNull String channelId, @NonNull String resolverId,
            long retentionMillis, boolean enabled, int priority, long updatedAtMillis) {
        this(providerId,channelId,"",resolverId,retentionMillis,enabled,priority,updatedAtMillis);
    }

    public ReplayProviderCapabilityEntity(@NonNull String providerId,
            @NonNull String channelId, @NonNull String playlistSourceId,
            @NonNull String resolverId, long retentionMillis, boolean enabled,
            int priority, long updatedAtMillis) {
        this.providerId = providerId;
        this.channelId = channelId;
        this.playlistSourceId = playlistSourceId;
        this.resolverId = resolverId;
        this.retentionMillis = retentionMillis;
        this.enabled = enabled;
        this.priority = priority;
        this.updatedAtMillis = updatedAtMillis;
    }
}
