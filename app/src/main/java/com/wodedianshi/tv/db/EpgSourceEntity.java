package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** User-configured EPG feed. A source is configuration, never an implicit replay provider. */
@Entity(tableName = "epg_sources",
    indices = {@Index(value = {"sourceUri"}, unique = true), @Index(value = {"enabled", "priority"})})
public class EpgSourceEntity {
    @PrimaryKey @NonNull public String sourceId;
    @NonNull public String displayName;
    @NonNull public String sourceType;
    @NonNull public String sourceUri;
    @NonNull public String timeZoneId;
    public boolean enabled;
    public int priority;
    public int refreshIntervalMinutes;
    public long lastAttemptAtMillis;
    public long lastSuccessAtMillis;
    @NonNull public String lastError;
    public long createdAtMillis;
    public long updatedAtMillis;

    public EpgSourceEntity(@NonNull String sourceId, @NonNull String displayName,
            @NonNull String sourceType, @NonNull String sourceUri, @NonNull String timeZoneId,
            boolean enabled, int priority, int refreshIntervalMinutes,
            long lastAttemptAtMillis, long lastSuccessAtMillis, @NonNull String lastError,
            long createdAtMillis, long updatedAtMillis) {
        this.sourceId = sourceId;
        this.displayName = displayName;
        this.sourceType = sourceType;
        this.sourceUri = sourceUri;
        this.timeZoneId = timeZoneId;
        this.enabled = enabled;
        this.priority = priority;
        this.refreshIntervalMinutes = refreshIntervalMinutes;
        this.lastAttemptAtMillis = lastAttemptAtMillis;
        this.lastSuccessAtMillis = lastSuccessAtMillis;
        this.lastError = lastError;
        this.createdAtMillis = createdAtMillis;
        this.updatedAtMillis = updatedAtMillis;
    }
}
