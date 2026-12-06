package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;
import java.util.List;

@Dao
public abstract class VodCatalogDao {
    // REPLACE deletes and reinserts the parent row in SQLite. With ON DELETE CASCADE
    // that silently removes every saved playback line during a metadata-only refresh.
    @Insert(onConflict=OnConflictStrategy.IGNORE)
    public abstract void insertCatalogItems(List<VodCatalogItemEntity> items);

    @Update
    public abstract void updateCatalogItems(List<VodCatalogItemEntity> items);

    @Transaction
    public void upsertCatalogItems(List<VodCatalogItemEntity> items) {
        if(items==null || items.isEmpty()) return;
        insertCatalogItems(items);
        updateCatalogItems(items);
    }

    @Insert(onConflict=OnConflictStrategy.REPLACE)
    public abstract void upsertSourceItems(List<VodCatalogSourceItemEntity> items);

    @Insert(onConflict=OnConflictStrategy.REPLACE)
    public abstract void upsertLines(List<VodPlaybackLineEntity> lines);

    @Insert(onConflict=OnConflictStrategy.REPLACE)
    public abstract void upsertEpisodes(List<VodPlaybackEpisodeEntity> episodes);

    @Query("SELECT * FROM vod_catalog_items WHERE catalogId=:catalogId LIMIT 1")
    public abstract VodCatalogItemEntity getItem(String catalogId);

    @Query("SELECT catalogId FROM vod_catalog_source_items WHERE sourceId=:sourceId AND sourceItemId=:sourceItemId ORDER BY lastSeenAtMillis DESC LIMIT 1")
    public abstract String findCatalogId(String sourceId,String sourceItemId);

    @Query("SELECT * FROM vod_catalog_items ORDER BY lastSeenAtMillis DESC, title COLLATE NOCASE LIMIT :limit")
    public abstract List<VodCatalogItemEntity> getRecent(int limit);

    @Query("SELECT * FROM vod_catalog_source_items WHERE catalogId=:catalogId")
    public abstract List<VodCatalogSourceItemEntity> getSourceItems(String catalogId);

    @Query("SELECT * FROM vod_playback_lines WHERE catalogId=:catalogId ORDER BY lineOrder,lineId")
    public abstract List<VodPlaybackLineEntity> getLines(String catalogId);

    @Query("SELECT * FROM vod_playback_episodes WHERE lineId=:lineId ORDER BY episodeOrder,episodeId")
    public abstract List<VodPlaybackEpisodeEntity> getEpisodes(String lineId);

    @Query("DELETE FROM vod_playback_lines WHERE sourceId=:sourceId AND sourceItemId=:sourceItemId")
    public abstract void deleteLinesForSourceItem(String sourceId,String sourceItemId);

    @Query("DELETE FROM vod_catalog_source_items WHERE sourceId=:sourceId AND sourceItemId=:sourceItemId")
    public abstract void deleteSourceItem(String sourceId,String sourceItemId);

    @Query("SELECT COUNT(*) FROM vod_catalog_items")
    public abstract int countItems();

    @Query("SELECT COUNT(*) FROM vod_playback_lines")
    public abstract int countLines();

    @Transaction
    public void saveSourceSnapshot(VodCatalogItemEntity item,
            VodCatalogSourceItemEntity sourceItem,
            List<VodPlaybackLineEntity> lines,
            List<VodPlaybackEpisodeEntity> episodes) {
        upsertCatalogItems(java.util.Collections.singletonList(item));
        upsertSourceItems(java.util.Collections.singletonList(sourceItem));
        // Sparse catalogue/list responses often omit play URLs; never erase a previously
        // discovered route set unless this response actually supplies replacement routes.
        if(lines!=null && !lines.isEmpty()) {
            deleteLinesForSourceItem(sourceItem.sourceId,sourceItem.sourceItemId);
            upsertLines(lines);
            if(episodes!=null && !episodes.isEmpty()) upsertEpisodes(episodes);
        }
    }

    @Transaction
    public void saveSearchResults(List<VodCatalogItemEntity> items,
            List<VodCatalogSourceItemEntity> sourceItems,
            List<VodPlaybackLineEntity> lines,
            List<VodPlaybackEpisodeEntity> episodes) {
        if(items!=null && !items.isEmpty()) upsertCatalogItems(items);
        if(sourceItems!=null && !sourceItems.isEmpty()) upsertSourceItems(sourceItems);
        if(lines!=null && !lines.isEmpty()) upsertLines(lines);
        if(episodes!=null && !episodes.isEmpty()) upsertEpisodes(episodes);
    }
}
