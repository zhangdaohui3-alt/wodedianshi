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
    @NonNull public String resolverId;
    public long retentionMillis;
    public boolean enabled;
    public int priority;
    public long updatedAtMillis;

    public ReplayProviderCapabilityEntity(@NonNull String providerId,
            @NonNull String channelId, @NonNull String resolverId,
            long retentionMillis, boolean enabled, int priority, long updatedAtMillis) {
        this.providerId = providerId;
        this.channelId = channelId;
        this.resolverId = resolverId;
        this.retentionMillis = retentionMillis;
        this.enabled = enabled;
        this.priority = priority;
        this.updatedAtMillis = updatedAtMillis;
    }
}
