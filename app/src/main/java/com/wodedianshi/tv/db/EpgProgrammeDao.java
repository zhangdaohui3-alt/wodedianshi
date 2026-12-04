package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

@Dao
public interface EpgProgrammeDao {
    /** IGNORE is intentional: REPLACE would delete the parent row and cascade away other providers. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertProgrammesIfAbsent(List<EpgProgrammeEntity> programmes);

    @Query("UPDATE epg_programmes SET "
            + "title = CASE WHEN length(:title) > length(title) THEN :title ELSE title END, "
            + "description = CASE WHEN length(:description) > length(description) THEN :description ELSE description END, "
            + "endMillis = MAX(endMillis, :endMillis), "
            + "updatedAtMillis = MAX(updatedAtMillis, :updatedAtMillis) "
            + "WHERE channelId = :channelId AND startMillis = :startMillis AND titleKey = :titleKey")
    void mergeProgrammeMetadata(String channelId, long startMillis, String titleKey,
            String title, String description, long endMillis, long updatedAtMillis);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertProviderIds(List<EpgProviderProgrammeIdEntity> providerIds);

    /** Programme rows and provider identities become visible atomically. */
    @Transaction
    default void upsertBatch(List<EpgProgrammeEntity> programmes,
            List<EpgProviderProgrammeIdEntity> providerIds) {
        if (programmes != null && !programmes.isEmpty()) {
            insertProgrammesIfAbsent(programmes);
            for (EpgProgrammeEntity programme : programmes) {
                mergeProgrammeMetadata(programme.channelId, programme.startMillis,
                        programme.titleKey, programme.title, programme.description,
                        programme.endMillis, programme.updatedAtMillis);
            }
        }
        if (providerIds != null && !providerIds.isEmpty()) upsertProviderIds(providerIds);
    }

    @Query("SELECT * FROM epg_programmes WHERE channelId = :channelId "
            + "AND startMillis < :untilMillis AND endMillis > :fromMillis "
            + "ORDER BY startMillis, titleKey")
    List<EpgProgrammeEntity> getProgrammeWindow(
            String channelId, long fromMillis, long untilMillis);

    /**
     * Reads the canonical programme and every provider-scoped replay ID in one
     * Room query. LEFT JOIN preserves programmes that have no replay provider.
     */
    @Query("SELECT p.channelId AS channelId, p.startMillis AS startMillis, "
            + "p.titleKey AS titleKey, p.title AS title, p.description AS description, "
            + "p.endMillis AS endMillis, p.updatedAtMillis AS updatedAtMillis, "
            + "ids.providerId AS providerId, ids.programmeId AS providerProgrammeId "
            + "FROM epg_programmes AS p LEFT JOIN epg_provider_programme_ids AS ids "
            + "ON ids.channelId = p.channelId AND ids.startMillis = p.startMillis "
            + "AND ids.titleKey = p.titleKey "
            + "WHERE p.channelId = :channelId AND p.startMillis < :untilMillis "
            + "AND p.endMillis > :fromMillis "
            + "ORDER BY p.startMillis, p.titleKey, ids.providerId")
    List<EpgProgrammeProviderProjection> getProgrammeWindowWithProviderIds(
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
