package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/** Persistence boundary for independently managed VOD providers. */
@Dao
public interface VodSourceDao {
    @Query("SELECT * FROM vod_sources ORDER BY enabled DESC, displayName COLLATE NOCASE, sourceKey")
    List<VodSourceEntity> getAll();

    @Query("SELECT * FROM vod_sources WHERE enabled = 1 ORDER BY displayName COLLATE NOCASE, sourceKey")
    List<VodSourceEntity> getEnabled();

    @Query("SELECT * FROM vod_sources WHERE sourceKey = :sourceKey LIMIT 1")
    VodSourceEntity getByKey(String sourceKey);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void put(VodSourceEntity source);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void putAll(List<VodSourceEntity> sources);

    @Query("UPDATE vod_sources SET enabled = :enabled, updatedAt = :updatedAt WHERE sourceKey = :sourceKey")
    int setEnabled(String sourceKey, boolean enabled, long updatedAt);

    @Query("UPDATE vod_sources SET lastSuccessAt = :observedAt, consecutiveFailures = 0, lastError = '', updatedAt = :observedAt WHERE sourceKey = :sourceKey")
    int markSuccess(String sourceKey, long observedAt);

    @Query("UPDATE vod_sources SET lastFailureAt = :observedAt, consecutiveFailures = consecutiveFailures + 1, lastError = :error, updatedAt = :observedAt WHERE sourceKey = :sourceKey")
    int markFailure(String sourceKey, long observedAt, String error);

    @Query("DELETE FROM vod_sources WHERE sourceKey = :sourceKey")
    int deleteByKey(String sourceKey);

    @Query("DELETE FROM vod_sources")
    void deleteAll();
}
