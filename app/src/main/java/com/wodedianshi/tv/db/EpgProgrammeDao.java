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

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertProviderIdsIfAbsent(List<EpgProviderProgrammeIdEntity> providerIds);

    @Query("UPDATE epg_provider_programme_ids SET programmeId = :programmeId, legacyOwned = 1 "
            + "WHERE providerId = :providerId AND channelId = :channelId "
            + "AND startMillis = :startMillis AND titleKey = :titleKey")
    void markLegacyProviderId(String providerId, String channelId, long startMillis,
            String titleKey, String programmeId);

    @Query("UPDATE epg_programmes SET legacyOwned = 1 WHERE channelId = :channelId "
            + "AND startMillis = :startMillis AND titleKey = :titleKey")
    void markLegacyProgramme(String channelId, long startMillis, String titleKey);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertProviderIdContributions(List<EpgProviderProgrammeIdSourceEntity> contributions);

    @Query("DELETE FROM epg_provider_programme_id_sources WHERE sourceId = :sourceId")
    void deleteProviderIdContributions(String sourceId);

    @Query("DELETE FROM epg_provider_programme_ids WHERE legacyOwned = 0 AND NOT EXISTS ("
            + "SELECT 1 FROM epg_provider_programme_id_sources owners "
            + "WHERE owners.providerId = epg_provider_programme_ids.providerId "
            + "AND owners.channelId = epg_provider_programme_ids.channelId "
            + "AND owners.startMillis = epg_provider_programme_ids.startMillis "
            + "AND owners.titleKey = epg_provider_programme_ids.titleKey)")
    int deleteOrphanedSourceOwnedProviderIds();

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertSourceContributions(List<EpgProgrammeSourceEntity> contributions);

    @Query("DELETE FROM epg_programme_sources WHERE sourceId = :sourceId")
    void deleteSourceContributions(String sourceId);

    @Query("SELECT COUNT(*) FROM epg_programme_sources WHERE sourceId = :sourceId")
    int countSourceContributions(String sourceId);

    /** Remove only source-owned rows; legacy rows without provenance are never inferred as disposable. */
    @Query("DELETE FROM epg_programmes WHERE legacyOwned = 0 AND NOT EXISTS ("
            + "SELECT 1 FROM epg_programme_sources owners "
            + "WHERE owners.channelId = epg_programmes.channelId "
            + "AND owners.startMillis = epg_programmes.startMillis "
            + "AND owners.titleKey = epg_programmes.titleKey)")
    int deleteOrphanedSourceOwnedProgrammes();

    /** Programme rows, provider identities and source ownership become visible atomically. */
    @Transaction
    default void upsertBatch(List<EpgProgrammeEntity> programmes,
            List<EpgProviderProgrammeIdEntity> providerIds) {
        upsertProgrammeRows(programmes);
        if (programmes != null) {
            for (EpgProgrammeEntity row : programmes) {
                markLegacyProgramme(row.channelId, row.startMillis, row.titleKey);
            }
        }
        if (providerIds != null && !providerIds.isEmpty()) {
            insertProviderIdsIfAbsent(providerIds);
            for (EpgProviderProgrammeIdEntity row : providerIds) {
                markLegacyProviderId(row.providerId, row.channelId, row.startMillis,
                        row.titleKey, row.programmeId);
            }
        }
    }

    /** Replace one complete feed's contribution set without exposing a partial snapshot. */
    @Transaction
    default void replaceSourceBatch(String sourceId, List<EpgProgrammeEntity> programmes,
            List<EpgProgrammeSourceEntity> contributions,
            List<EpgProviderProgrammeIdEntity> providerIds,
            List<EpgProviderProgrammeIdSourceEntity> providerIdContributions) {
        upsertProgrammeRows(programmes);
        deleteSourceContributions(sourceId);
        deleteProviderIdContributions(sourceId);
        if (contributions != null && !contributions.isEmpty()) {
            insertSourceContributions(contributions);
        }
        if (providerIds != null && !providerIds.isEmpty()) {
            insertProviderIdsIfAbsent(providerIds);
        }
        if (providerIdContributions != null && !providerIdContributions.isEmpty()) {
            insertProviderIdContributions(providerIdContributions);
        }
        deleteOrphanedSourceOwnedProviderIds();
        deleteOrphanedSourceOwnedProgrammes();
    }

    default void upsertProgrammeRows(List<EpgProgrammeEntity> programmes) {
        if (programmes == null || programmes.isEmpty()) return;
        insertProgrammesIfAbsent(programmes);
        for (EpgProgrammeEntity programme : programmes) {
            mergeProgrammeMetadata(programme.channelId, programme.startMillis,
                    programme.titleKey, programme.title, programme.description,
                    programme.endMillis, programme.updatedAtMillis);
        }
    }

    @Query("SELECT * FROM epg_programmes WHERE channelId = :channelId "
            + "AND startMillis < :untilMillis AND endMillis > :fromMillis "
            + "ORDER BY startMillis, titleKey")
    List<EpgProgrammeEntity> getProgrammeWindow(
            String channelId, long fromMillis, long untilMillis);

    @Query("SELECT * FROM epg_provider_programme_ids WHERE providerId = :providerId "
            + "AND channelId = :channelId AND startMillis = :startMillis "
            + "AND titleKey = :titleKey AND legacyOwned = 1 LIMIT 1")
    EpgProviderProgrammeIdEntity getProviderProgrammeId(
            String providerId, String channelId, long startMillis, String titleKey);

    /** Prefer the highest-priority configured feed's own upstream programme ID. */
    @Query("SELECT owners.programmeId FROM epg_provider_programme_id_sources owners "
            + "INNER JOIN epg_sources sources ON sources.sourceId = owners.sourceId "
            + "WHERE owners.providerId = :providerId AND owners.channelId = :channelId "
            + "AND owners.startMillis = :startMillis AND owners.titleKey = :titleKey "
            + "AND sources.enabled = 1 "
            + "ORDER BY sources.priority DESC, sources.sourceId ASC LIMIT 1")
    String getPreferredSourceProviderProgrammeId(
            String providerId, String channelId, long startMillis, String titleKey);

    @Query("SELECT COUNT(*) FROM epg_programmes WHERE channelId = :channelId "
            + "AND startMillis < :untilMillis AND endMillis > :fromMillis")
    int countProgrammeWindow(String channelId, long fromMillis, long untilMillis);

    /** Expiring a programme cascades its provider-specific IDs and source owners. */
    @Query("DELETE FROM epg_programmes WHERE endMillis < :cutoffMillis")
    int deleteExpiredBefore(long cutoffMillis);

    @Query("DELETE FROM epg_programmes WHERE channelId = :channelId")
    int deleteChannelProgrammes(String channelId);
}
