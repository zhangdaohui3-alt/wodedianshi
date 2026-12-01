package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

@Dao
public interface VodSourceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertIfAbsent(VodSourceEntity source);

    @Query("UPDATE vod_sources SET displayName=:displayName, sourceKind=:sourceKind, "
            + "endpoint=:endpoint, sourceKey=:sourceKey, enabled=:enabled, "
            + "searchable=:searchable, quickSearch=:quickSearch, filterable=:filterable, "
            + "categories=:categories, playUrl=:playUrl, priority=:priority, "
            + "lastAttemptAtMillis=:lastAttemptAtMillis, lastSuccessAtMillis=:lastSuccessAtMillis, "
            + "consecutiveFailures=:consecutiveFailures, cooldownUntilMillis=:cooldownUntilMillis, "
            + "lastError=:lastError, updatedAtMillis=:updatedAtMillis WHERE sourceId=:sourceId")
    int updateConfiguration(String sourceId, String displayName, String sourceKind,
            String endpoint, String sourceKey, boolean enabled, boolean searchable,
            boolean quickSearch, boolean filterable, String categories, String playUrl,
            int priority, long lastAttemptAtMillis, long lastSuccessAtMillis,
            int consecutiveFailures, long cooldownUntilMillis, String lastError,
            long updatedAtMillis);

    @Transaction
    default void upsert(VodSourceEntity source) {
        insertIfAbsent(source);
        updateConfiguration(source.sourceId, source.displayName, source.sourceKind,
                source.endpoint, source.sourceKey, source.enabled, source.searchable,
                source.quickSearch, source.filterable, source.categories, source.playUrl,
                source.priority, source.lastAttemptAtMillis,source.lastSuccessAtMillis,
                source.consecutiveFailures,source.cooldownUntilMillis,source.lastError,
                source.updatedAtMillis);
    }

    /** A configuration import is one transaction: interrupted imports cannot leave half a source list. */
    @Transaction
    default void upsertAll(List<VodSourceEntity> sources) {
        if(sources==null || sources.isEmpty()) return;
        for(VodSourceEntity source:sources) upsert(source);
    }

    @Query("SELECT * FROM vod_sources ORDER BY priority DESC, displayName COLLATE NOCASE, sourceId")
    List<VodSourceEntity> getAll();

    @Query("SELECT * FROM vod_sources WHERE enabled=1 ORDER BY priority DESC, sourceId")
    List<VodSourceEntity> getEnabled();

    @Query("SELECT * FROM vod_sources WHERE sourceId=:sourceId LIMIT 1")
    VodSourceEntity getById(String sourceId);

    @Query("UPDATE vod_sources SET enabled=:enabled, updatedAtMillis=:updatedAt "
            + "WHERE sourceId=:sourceId")
    int setEnabled(String sourceId, boolean enabled, long updatedAt);

    /** Explicit re-enable clears stale circuit-breaker state after a source is corrected. */
    @Query("UPDATE vod_sources SET enabled=1, lastAttemptAtMillis=0, "
            + "consecutiveFailures=0, cooldownUntilMillis=0, lastError='', "
            + "updatedAtMillis=:updatedAt WHERE sourceId=:sourceId")
    int enableAndResetHealth(String sourceId, long updatedAt);

    @Query("UPDATE vod_sources SET lastAttemptAtMillis=:attemptAt, "
            + "lastSuccessAtMillis=:successAt, consecutiveFailures=:failures, "
            + "cooldownUntilMillis=:cooldownUntil, lastError=:error, updatedAtMillis=:updatedAt "
            + "WHERE sourceId=:sourceId")
    int recordHealth(String sourceId, long attemptAt, long successAt, int failures,
            long cooldownUntil, String error, long updatedAt);

    @Query("DELETE FROM vod_sources WHERE sourceId=:sourceId")
    int deleteById(String sourceId);

    @Query("SELECT COUNT(*) FROM vod_sources")
    int count();
}
