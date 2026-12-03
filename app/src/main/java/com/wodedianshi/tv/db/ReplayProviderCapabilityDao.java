package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface ReplayProviderCapabilityDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(ReplayProviderCapabilityEntity capability);

    @Query("SELECT * FROM replay_provider_capabilities WHERE channelId = :channelId ORDER BY priority DESC, providerId")
    List<ReplayProviderCapabilityEntity> getForChannel(String channelId);

    @Query("SELECT * FROM replay_provider_capabilities WHERE channelId = :channelId AND enabled = 1 ORDER BY priority DESC, providerId")
    List<ReplayProviderCapabilityEntity> getEnabledForChannel(String channelId);

    @Query("SELECT * FROM replay_provider_capabilities WHERE providerId = :providerId AND channelId = :channelId LIMIT 1")
    ReplayProviderCapabilityEntity get(String providerId, String channelId);

    @Query("UPDATE replay_provider_capabilities SET enabled = :enabled, updatedAtMillis = :updatedAtMillis WHERE providerId = :providerId AND channelId = :channelId")
    int setEnabled(String providerId, String channelId, boolean enabled, long updatedAtMillis);

    @Query("DELETE FROM replay_provider_capabilities WHERE providerId = :providerId AND channelId = :channelId")
    int delete(String providerId, String channelId);
}
