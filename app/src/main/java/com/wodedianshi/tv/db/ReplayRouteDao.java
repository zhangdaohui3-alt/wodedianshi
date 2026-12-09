package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

/** Persistence API for replay-only provider routes; never writes live source rows. */
@Dao
public interface ReplayRouteDao {
    @Query("SELECT * FROM replay_routes WHERE channelKey=:channelKey "
            + "ORDER BY score DESC, fetchedAt DESC LIMIT 40")
    List<ReplayRouteEntity> forChannel(String channelKey);

    @Query("SELECT * FROM replay_routes WHERE channelKey IN (:keys) "
            + "OR providerChannelId IN (:keys) "
            + "ORDER BY score DESC, fetchedAt DESC LIMIT 40")
    List<ReplayRouteEntity> forChannelKeys(List<String> keys);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(List<ReplayRouteEntity> routes);

    @Query("DELETE FROM replay_routes WHERE feedId=:feedId")
    void clearFeed(String feedId);

    @Query("DELETE FROM replay_routes WHERE feedId=:feedId AND fetchedAt<:cutoff")
    int pruneFeed(String feedId, long cutoff);

    @Query("SELECT COUNT(*) FROM replay_routes WHERE feedId=:feedId")
    int countFeed(String feedId);
}
