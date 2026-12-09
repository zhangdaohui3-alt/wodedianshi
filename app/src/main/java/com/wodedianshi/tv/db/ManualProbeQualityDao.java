package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface ManualProbeQualityDao {
    @Query("SELECT * FROM manual_probe_quality WHERE owner=:owner AND sourceKey IN (:keys)")
    List<ManualProbeQualityEntity> load(String owner,List<String> keys);
    // Select the private row even when both values are null. Only a missing
    // private row inherits the corresponding published row.
    @Query("SELECT * FROM manual_probe_quality WHERE owner=:owner AND sourceKey IN (:keys) "
        + "UNION ALL SELECT p.* FROM manual_probe_quality p "
        + "WHERE p.owner=:published AND p.sourceKey IN (:keys) "
        + "AND NOT EXISTS (SELECT 1 FROM manual_probe_quality r "
        + "WHERE r.owner=:owner AND r.sourceKey=p.sourceKey)")
    List<ManualProbeQualityEntity> loadInherited(String owner,String published,List<String> keys);
    @Query("SELECT * FROM manual_probe_quality WHERE owner=:owner AND sourceKey=:key LIMIT 1")
    ManualProbeQualityEntity find(String owner,String key);
    @Query("SELECT * FROM manual_probe_quality WHERE owner=:owner AND sourceKey>:after ORDER BY sourceKey LIMIT :limit")
    List<ManualProbeQualityEntity> page(String owner,String after,int limit);
    @Query("SELECT sourceKey FROM manual_probe_quality WHERE owner=:owner AND sourceKey>:after "
        + "AND observedAt>0 AND observedAt<=:cutoff ORDER BY sourceKey LIMIT :limit")
    List<String> expiredKeys(String owner,String after,long cutoff,int limit);
    @Query("SELECT sourceKey FROM manual_probe_quality WHERE owner=:owner AND sourceKey>:after ORDER BY sourceKey LIMIT :limit")
    List<String> pageKeys(String owner,String after,int limit);
    @Query("INSERT OR REPLACE INTO manual_probe_quality (owner,sourceKey,score,failureStreak,observedAt,width,height,resolutionObservedAt,playbackVerified) "
        + "SELECT :target,s.sourceKey,s.score,s.failureStreak,s.observedAt,CASE WHEN s.playbackVerified=1 THEN s.width ELSE COALESCE(p.width,s.width) END,CASE WHEN s.playbackVerified=1 THEN s.height ELSE COALESCE(p.height,s.height) END,"
        + "CASE WHEN s.playbackVerified=1 THEN s.resolutionObservedAt ELSE COALESCE(p.resolutionObservedAt,s.resolutionObservedAt) END,"
        + "CASE WHEN s.playbackVerified=1 THEN 1 ELSE COALESCE(p.playbackVerified,s.playbackVerified) END "
        + "FROM manual_probe_quality s LEFT JOIN manual_probe_quality p ON p.owner=:target AND p.sourceKey=s.sourceKey "
        + "WHERE s.owner=:source AND s.sourceKey>:after AND s.sourceKey<=:through")
    void copyRange(String source,String target,String after,String through);
    @Query("INSERT OR REPLACE INTO manual_probe_quality (owner,sourceKey,score,failureStreak,observedAt,width,height,resolutionObservedAt,playbackVerified) "
        + "SELECT :target,s.sourceKey,s.score,s.failureStreak,s.observedAt,CASE WHEN s.playbackVerified=1 THEN s.width ELSE COALESCE(p.width,s.width) END,CASE WHEN s.playbackVerified=1 THEN s.height ELSE COALESCE(p.height,s.height) END,"
        + "CASE WHEN s.playbackVerified=1 THEN s.resolutionObservedAt ELSE COALESCE(p.resolutionObservedAt,s.resolutionObservedAt) END,"
        + "CASE WHEN s.playbackVerified=1 THEN 1 ELSE COALESCE(p.playbackVerified,s.playbackVerified) END "
        + "FROM manual_probe_quality s LEFT JOIN manual_probe_quality p ON p.owner=:target AND p.sourceKey=s.sourceKey "
        + "WHERE s.owner=:source AND s.sourceKey IN (:keys)")
    void copyKeys(String source,String target,List<String> keys);
    @Query("DELETE FROM manual_probe_quality WHERE owner=:owner AND sourceKey IN (:keys)")
    void removeKeys(String owner,List<String> keys);
    @Query("DELETE FROM manual_probe_quality WHERE owner=:owner AND sourceKey IN (:keys) "
        + "AND score IS NULL AND failureStreak IS NULL AND width IS NULL AND height IS NULL AND playbackVerified=0")
    void removeEmptyKeys(String owner,List<String> keys);
    @Query("UPDATE manual_probe_quality SET score=:score,failureStreak=:failureStreak,observedAt=:observedAt,"
        + "width=COALESCE(:width,width),height=COALESCE(:height,height),"
        + "resolutionObservedAt=CASE WHEN :width IS NOT NULL AND :height IS NOT NULL "
        + "THEN :resolutionObservedAt ELSE resolutionObservedAt END,"
        + "WHERE owner=:owner AND sourceKey=:sourceKey")
    int updateOne(String owner,String sourceKey,Integer score,Integer failureStreak,long observedAt,
            Integer width,Integer height,long resolutionObservedAt);
    @Insert(onConflict=OnConflictStrategy.REPLACE)
    void insertOne(ManualProbeQualityEntity row);
    @Query("UPDATE manual_probe_quality SET width=:width,height=:height,resolutionObservedAt=:observedAt,observedAt=:observedAt,playbackVerified=1 "
        + "WHERE owner=:owner AND sourceKey=:sourceKey")
    int updateResolution(String owner,String sourceKey,int width,int height,long observedAt);
    @androidx.room.Transaction
    default void put(List<ManualProbeQualityEntity> rows){
        for(ManualProbeQualityEntity row:rows){
            if(updateOne(row.owner,row.sourceKey,row.score,row.failureStreak,row.observedAt,
                    row.width,row.height,row.resolutionObservedAt)==0)insertOne(row);
        }
    }
    @Query("DELETE FROM manual_probe_quality WHERE owner=:owner")
    void clearOwner(String owner);
    @Query("DELETE FROM manual_probe_quality WHERE owner=:owner AND score IS NULL AND failureStreak IS NULL "
        + "AND width IS NULL AND height IS NULL AND playbackVerified=0")
    int removeEmptyRows(String owner);
    @Query("UPDATE manual_probe_quality SET owner=:published WHERE owner=:owner")
    void publish(String owner,String published);
}
