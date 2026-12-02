package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

@Dao
public interface EpgSourceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(EpgSourceEntity source);

    @Query("SELECT * FROM epg_sources ORDER BY priority DESC, displayName COLLATE NOCASE")
    List<EpgSourceEntity> getAll();

    @Query("SELECT * FROM epg_sources WHERE enabled = 1 ORDER BY priority DESC, sourceId")
    List<EpgSourceEntity> getEnabled();

    @Query("SELECT * FROM epg_sources WHERE sourceId = :sourceId LIMIT 1")
    EpgSourceEntity getById(String sourceId);

    @Query("SELECT * FROM epg_sources WHERE sourceUri = :sourceUri LIMIT 1")
    EpgSourceEntity getByUri(String sourceUri);

    @Query("UPDATE epg_sources SET enabled = :enabled, updatedAtMillis = :updatedAtMillis WHERE sourceId = :sourceId")
    int setEnabled(String sourceId, boolean enabled, long updatedAtMillis);

    @Query("UPDATE epg_sources SET lastAttemptAtMillis = :attemptAt, lastSuccessAtMillis = :successAt, lastError = :error, updatedAtMillis = :updatedAt WHERE sourceId = :sourceId")
    int recordRefresh(String sourceId, long attemptAt, long successAt, String error, long updatedAt);

    @Query("DELETE FROM epg_sources WHERE sourceId = :sourceId")
    int deleteById(String sourceId);

    @Query("DELETE FROM epg_programmes WHERE legacyOwned = 0 AND NOT EXISTS ("
            + "SELECT 1 FROM epg_programme_sources owners "
            + "WHERE owners.channelId = epg_programmes.channelId "
            + "AND owners.startMillis = epg_programmes.startMillis "
            + "AND owners.titleKey = epg_programmes.titleKey)")
    int deleteOrphanedSourceOwnedProgrammes();

    @Query("DELETE FROM epg_provider_programme_ids WHERE legacyOwned = 0 AND NOT EXISTS ("
            + "SELECT 1 FROM epg_provider_programme_id_sources owners "
            + "WHERE owners.providerId = epg_provider_programme_ids.providerId "
            + "AND owners.channelId = epg_provider_programme_ids.channelId "
            + "AND owners.startMillis = epg_provider_programme_ids.startMillis "
            + "AND owners.titleKey = epg_provider_programme_ids.titleKey)")
    int deleteOrphanedSourceOwnedProviderIds();

    /** Source deletion cascades ownership removal and orphan cleanup in one transaction. */
    @Transaction
    default int deleteSourceAndCleanup(String sourceId) {
        int deleted = deleteById(sourceId);
        if (deleted > 0) {
            deleteOrphanedSourceOwnedProviderIds();
            deleteOrphanedSourceOwnedProgrammes();
        }
        return deleted;
    }
}
