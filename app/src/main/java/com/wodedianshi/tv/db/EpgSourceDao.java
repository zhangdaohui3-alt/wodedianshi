package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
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
}
