package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.Collections;
import java.util.List;

@Dao
public interface EpgProgrammeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertProgrammes(List<EpgProgrammeEntity> programmes);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertProviderIds(List<EpgProviderProgrammeIdEntity> providerIds);

    /** Programme rows and provider identities become visible atomically. */
    @Transaction
    default void upsertBatch(List<EpgProgrammeEntity> programmes,
            List<EpgProviderProgrammeIdEntity> providerIds) {
        if (programmes != null && !programmes.isEmpty()) upsertProgrammes(programmes);
        if (providerIds != null && !providerIds.isEmpty()) upsertProviderIds(providerIds);
    }

    @Query("SELECT * FROM epg_programmes WHERE channelId = :channelId "
            + "AND startMillis < :untilMillis AND endMillis > :fromMillis "
            + "ORDER BY startMillis, titleKey")
    List<EpgProgrammeEntity> getProgrammeWindow(
            String channelId, long fromMillis, long untilMillis);

    @Query("SELECT * FROM epg_provider_programme_ids WHERE providerId = :providerId "
            + "AND channelId = :channelId AND startMillis = :startMillis "
            + "AND titleKey = :titleKey LIMIT 1")
    EpgProviderProgrammeIdEntity getProviderProgrammeId(
            String providerId, String channelId, long startMillis, String titleKey);

    @Query("SELECT COUNT(*) FROM epg_programmes WHERE channelId = :channelId "
            + "AND startMillis < :untilMillis AND endMillis > :fromMillis")
    int countProgrammeWindow(String channelId, long fromMillis, long untilMillis);

    /** Expiring a programme cascades its provider-specific IDs in the same DB operation. */
    @Query("DELETE FROM epg_programmes WHERE endMillis < :cutoffMillis")
    int deleteExpiredBefore(long cutoffMillis);

    @Query("DELETE FROM epg_programmes WHERE channelId = :channelId")
    int deleteChannelProgrammes(String channelId);
}
