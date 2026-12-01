package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Durable registry entry for one imported VOD provider.
 *
 * Provider metadata is kept separate from resolved media URLs and playback
 * history. A source can be disabled or unhealthy without affecting other
 * providers, the VOD catalogue, or live TV.
 */
@Entity(tableName = "vod_sources", indices = {
        @Index("enabled"),
        @Index("updatedAt")
})
public class VodSourceEntity {
    @PrimaryKey @NonNull public String sourceKey;
    @NonNull public String displayName;
    @NonNull public String apiUrl;
    @NonNull public String ext;
    public int sourceType;
    public boolean searchable;
    public boolean quickSearch;
    public boolean filterable;
    public boolean enabled;
    public long importedAt;
    public long updatedAt;
    public long lastSuccessAt;
    public long lastFailureAt;
    public int consecutiveFailures;
    @NonNull public String lastError;

    public VodSourceEntity(@NonNull String sourceKey, @NonNull String displayName,
            @NonNull String apiUrl, @NonNull String ext, int sourceType,
            boolean searchable, boolean quickSearch, boolean filterable, boolean enabled,
            long importedAt, long updatedAt, long lastSuccessAt, long lastFailureAt,
            int consecutiveFailures, @NonNull String lastError) {
        this.sourceKey = sourceKey;
        this.displayName = displayName;
        this.apiUrl = apiUrl;
        this.ext = ext;
        this.sourceType = sourceType;
        this.searchable = searchable;
        this.quickSearch = quickSearch;
        this.filterable = filterable;
        this.enabled = enabled;
        this.importedAt = importedAt;
        this.updatedAt = updatedAt;
        this.lastSuccessAt = lastSuccessAt;
        this.lastFailureAt = lastFailureAt;
        this.consecutiveFailures = Math.max(0, consecutiveFailures);
        this.lastError = lastError;
    }
}
