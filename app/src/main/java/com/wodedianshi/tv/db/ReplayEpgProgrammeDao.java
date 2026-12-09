package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

/** Storage for the provider's own day-based replay EPG, independent of XMLTV. */
@Dao
public interface ReplayEpgProgrammeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<ReplayEpgProgrammeEntity> programmes);

    @Query("DELETE FROM replay_epg_programmes WHERE feedId=:feedId AND channelId=:channelId")
    void deleteForChannel(String feedId, String channelId);

    @Transaction
    default void replaceForChannel(String feedId, String channelId,
            List<ReplayEpgProgrammeEntity> programmes) {
        deleteForChannel(feedId, channelId);
        if (programmes != null && !programmes.isEmpty()) insertAll(programmes);
    }

    @Query("SELECT * FROM replay_epg_programmes WHERE channelId=:channelId "
            + "AND startEpochSeconds<:windowEnd AND endEpochSeconds>:windowStart "
            + "ORDER BY startEpochSeconds")
    List<ReplayEpgProgrammeEntity> getForChannelWindow(
            String channelId, long windowStart, long windowEnd);

    @Query("SELECT COUNT(*) FROM replay_epg_programmes WHERE feedId=:feedId AND channelId=:channelId")
    int countForChannel(String feedId, String channelId);
}
