package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Persisted user-imported VOD catalogue source. Credentials are never logged by this layer. */
@Entity(tableName = "vod_sources", indices = {
        @Index(value = {"enabled", "priority", "displayName"}),
        @Index(value = {"sourceKind", "enabled"})
})
public class VodSourceEntity {
    @PrimaryKey @NonNull public String sourceId;
    @NonNull public String displayName;
    @NonNull public String sourceKind;
    @NonNull public String endpoint;
    @NonNull public String sourceKey;
    public boolean enabled;
    public boolean searchable;
    public boolean quickSearch;
    public boolean filterable;
    @NonNull public String categories;
    @NonNull public String playUrl;
    public int priority;
    public long createdAtMillis;
    public long updatedAtMillis;
    public long lastAttemptAtMillis;
    public long lastSuccessAtMillis;
    public int consecutiveFailures;
    public long cooldownUntilMillis;
    @NonNull public String lastError;

    public VodSourceEntity(@NonNull String sourceId, @NonNull String displayName,
            @NonNull String sourceKind, @NonNull String endpoint, @NonNull String sourceKey,
            boolean enabled, boolean searchable, boolean quickSearch, boolean filterable,
            @NonNull String categories, @NonNull String playUrl, int priority,
            long createdAtMillis, long updatedAtMillis, long lastAttemptAtMillis,
            long lastSuccessAtMillis, int consecutiveFailures, long cooldownUntilMillis,
            @NonNull String lastError) {
        this.sourceId=sourceId; this.displayName=displayName; this.sourceKind=sourceKind;
        this.endpoint=endpoint; this.sourceKey=sourceKey; this.enabled=enabled;
        this.searchable=searchable; this.quickSearch=quickSearch; this.filterable=filterable;
        this.categories=categories; this.playUrl=playUrl; this.priority=priority;
        this.createdAtMillis=createdAtMillis; this.updatedAtMillis=updatedAtMillis;
        this.lastAttemptAtMillis=lastAttemptAtMillis; this.lastSuccessAtMillis=lastSuccessAtMillis;
        this.consecutiveFailures=consecutiveFailures; this.cooldownUntilMillis=cooldownUntilMillis;
        this.lastError=lastError;
    }
}
