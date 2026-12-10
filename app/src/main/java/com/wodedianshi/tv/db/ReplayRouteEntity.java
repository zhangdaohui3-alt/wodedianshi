package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;

/**
 * A provider-published replay route. Deliberately separate from backup_sources:
 * replay-only URLs must never become live failover candidates.
 */
@Entity(tableName = "replay_routes",
        primaryKeys = {"feedId", "channelKey", "sourceUrl"},
        indices = {@Index(value = {"channelKey", "score"}),
                @Index(value = {"providerChannelId", "score"})})
public final class ReplayRouteEntity {
    @NonNull public String feedId;
    @NonNull public String channelKey;
    @NonNull public String providerChannelId;
    @NonNull public String sourceUrl;
    @NonNull public String catchupDays;
    @NonNull public String isp;
    @NonNull public String bandwidth;
    @NonNull public String videoFormat;
    @NonNull public String audioFormat;
    @NonNull public String timeshift;
    @NonNull public String work;
    public int score;
    public long fetchedAt;

    public ReplayRouteEntity(@NonNull String feedId, @NonNull String channelKey,
            @NonNull String providerChannelId, @NonNull String sourceUrl,
            @NonNull String catchupDays, @NonNull String isp, @NonNull String bandwidth,
            @NonNull String videoFormat, @NonNull String audioFormat,
            @NonNull String timeshift, @NonNull String work, int score, long fetchedAt) {
        this.feedId = feedId;
        this.channelKey = channelKey;
        this.providerChannelId = providerChannelId;
        this.sourceUrl = sourceUrl;
        this.catchupDays = catchupDays;
        this.isp = isp;
        this.bandwidth = bandwidth;
        this.videoFormat = videoFormat;
        this.audioFormat = audioFormat;
        this.timeshift = timeshift;
        this.work = work;
        this.score = score;
        this.fetchedAt = fetchedAt;
    }
}
