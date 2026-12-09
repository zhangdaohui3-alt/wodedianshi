package com.wodedianshi.tv.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.Collections;
import java.util.List;

/** Storage operations for independent replay routes; never mutates live sources. */
@Dao
public interface ReplayLineDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<ReplayLineEntity> lines);

    @Query("DELETE FROM replay_list_table WHERE ename=:ename")
    void deleteForChannel(String ename);

    @Query("SELECT * FROM replay_list_table WHERE ename=:ename ORDER BY score DESC, src")
    List<ReplayLineEntity> getForChannel(String ename);

    /** Super iTV's observed replay route query: matching ISP or CDN, score >= 7, top 10. */
    @Query("SELECT * FROM replay_list_table WHERE ename=:ename "
            + "AND (isp=:isp OR isp='cdn') AND score>=7 "
            + "ORDER BY score DESC LIMIT 10")
    List<ReplayLineEntity> getQualifiedForChannelAndIsp(String ename, String isp);

    /** Secondary Super iTV route pool: all remaining candidates, best 40 by score. */
    @Query("SELECT * FROM replay_list_table WHERE ename=:ename "
            + "ORDER BY score DESC LIMIT 40")
    List<ReplayLineEntity> getFallbackForChannel(String ename);

    @Query("SELECT COUNT(*) FROM replay_list_table WHERE ename=:ename")
    int countForChannel(String ename);

    @Transaction
    default void replaceForChannel(String ename, List<ReplayLineEntity> lines) {
        deleteForChannel(ename);
        if (lines != null && !lines.isEmpty()) insertAll(lines);
    }

    @Transaction
    default void clearForChannel(String ename) {
        deleteForChannel(ename);
    }
}
