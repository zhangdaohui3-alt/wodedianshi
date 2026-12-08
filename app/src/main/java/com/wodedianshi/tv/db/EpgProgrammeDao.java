package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

@Dao
public interface EpgProgrammeDao {
    @Insert(onConflict=OnConflictStrategy.REPLACE)
    void insertAll(List<EpgProgrammeEntity> programmes);

    @Query("DELETE FROM epg_programmes WHERE feedId=:feedId")
    void deleteFeed(String feedId);

    /** Publish only a completely downloaded, parsed and mapped feed in one transaction. */
    @Transaction
    default void replaceFeed(String feedId,List<EpgProgrammeEntity> programmes) {
        deleteFeed(feedId);
        if(programmes!=null&&!programmes.isEmpty())insertAll(programmes);
    }

    @Query("SELECT * FROM epg_programmes WHERE channelId=:channelId "
            +"AND startMillis<:windowEnd AND endMillis>:windowStart "
            +"ORDER BY startMillis,feedId")
    List<EpgProgrammeEntity> getForChannelWindow(String channelId,long windowStart,long windowEnd);

    /** Distinct canonical channel IDs with EPG coverage in the requested window. */
    @Query("SELECT DISTINCT channelId FROM epg_programmes "
            +"WHERE startMillis<:windowEnd AND endMillis>:windowStart "
            +"ORDER BY channelId")
    List<String> getChannelIdsForWindow(long windowStart,long windowEnd);

    @Query("DELETE FROM epg_programmes WHERE endMillis<:cutoffMillis")
    int deleteExpired(long cutoffMillis);

    @Query("SELECT COUNT(*) FROM epg_programmes WHERE feedId=:feedId")
    int countForFeed(String feedId);
}
