package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;

/**
 * Replay EPG payload kept separate from generic XMLTV data.
 * startEpochSeconds/endEpochSeconds are preserved in the provider's wire unit.
 */
@Entity(tableName = "replay_epg_programmes",
        primaryKeys = {"feedId", "channelId", "startEpochSeconds"},
        indices = {@Index(value = {"channelId", "startEpochSeconds", "endEpochSeconds"}),
                @Index(value = {"feedId", "channelId"})})
public class ReplayEpgProgrammeEntity {
    @NonNull public String feedId;
    @NonNull public String channelId;
    @NonNull public String providerChannelId;
    public long startEpochSeconds;
    public long endEpochSeconds;
    @NonNull public String title;
    @NonNull public String path;
    @NonNull public String status;
    public long fetchedAt;

    public ReplayEpgProgrammeEntity(@NonNull String feedId, @NonNull String channelId,
            @NonNull String providerChannelId, long startEpochSeconds, long endEpochSeconds,
            @NonNull String title, @NonNull String path, @NonNull String status, long fetchedAt) {
        this.feedId = clean(feedId);
        this.channelId = clean(channelId);
        this.providerChannelId = clean(providerChannelId);
        this.startEpochSeconds = startEpochSeconds;
        this.endEpochSeconds = endEpochSeconds;
        this.title = clean(title);
        this.path = clean(path);
        this.status = clean(status);
        this.fetchedAt = fetchedAt;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
