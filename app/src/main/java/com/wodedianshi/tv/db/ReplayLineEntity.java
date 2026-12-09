package com.wodedianshi.tv.db;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/**
 * Replay-line catalogue matching the observed Super iTV replay_list_table columns.
 * This table is deliberately separate from live backup_sources.
 */
@Entity(tableName = "replay_list_table",
        primaryKeys = {"ename", "src", "isp", "bt", "psize", "vfmt", "afmt", "timeshift", "score", "work"},
        indices = {@Index("ename"), @Index("score")})
public class ReplayLineEntity {
    @NonNull @ColumnInfo(name = "ename") public String ename;
    @NonNull @ColumnInfo(name = "src") public String src;
    @NonNull @ColumnInfo(name = "isp") public String isp;
    @ColumnInfo(name = "bt") public int bt;
    @NonNull @ColumnInfo(name = "psize") public String psize;
    @NonNull @ColumnInfo(name = "vfmt") public String vfmt;
    @NonNull @ColumnInfo(name = "afmt") public String afmt;
    @NonNull @ColumnInfo(name = "timeshift") public String timeshift;
    @ColumnInfo(name = "score") public int score;
    @NonNull @ColumnInfo(name = "work") public String work;

    public ReplayLineEntity(@NonNull String ename, @NonNull String src,
            @NonNull String isp, int bt, @NonNull String psize,
            @NonNull String vfmt, @NonNull String afmt,
            @NonNull String timeshift, int score, @NonNull String work) {
        this.ename = clean(ename);
        this.src = clean(src);
        this.isp = clean(isp);
        this.bt = bt;
        this.psize = clean(psize);
        this.vfmt = clean(vfmt);
        this.afmt = clean(afmt);
        this.timeshift = clean(timeshift);
        this.score = score;
        this.work = clean(work);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
