package com.wodedianshi.tv.db;

import androidx.room.Room;
import android.content.Context;
import java.util.Arrays;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReplayLineDaoTest {
    private AppDatabase database;

    @Before public void setUp() {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
    }

    @After public void tearDown() {
        if (database != null) database.close();
    }

    @Test public void replayRoutesAreStoredSeparatelyAndRankedByObservedScore() {
        ReplayLineEntity lower = new ReplayLineEntity("CCTV-1",
                "https://replay.invalid/low", "telecom", 4000,
                "720P", "h264", "aac", "", 4, "ready");
        ReplayLineEntity higher = new ReplayLineEntity("CCTV-1",
                "https://replay.invalid/high", "unicom", 8000,
                "1080P", "h265", "aac", "opaque-timeshift", 9, "ready");

        database.replayLineDao().replaceForChannel("CCTV-1", Arrays.asList(lower, higher));

        assertEquals(2, database.replayLineDao().countForChannel("CCTV-1"));
        assertEquals("https://replay.invalid/high",
                database.replayLineDao().getForChannel("CCTV-1").get(0).src);
        assertEquals(0, database.channelDao().getBackupSourcesForChannel("CCTV-1").size());
    }

    @Test public void replaceIsAtomicAtDaoBoundaryAndEmptyListClearsOnlyThatChannel() {
        ReplayLineEntity first = new ReplayLineEntity("CCTV-1",
                "https://replay.invalid/a", "", 0, "", "", "", "", 0, "");
        ReplayLineEntity second = new ReplayLineEntity("CCTV-2",
                "https://replay.invalid/b", "", 0, "", "", "", "", 0, "");
        database.replayLineDao().replaceForChannel("CCTV-1", Collections.singletonList(first));
        database.replayLineDao().replaceForChannel("CCTV-2", Collections.singletonList(second));

        database.replayLineDao().replaceForChannel("CCTV-1", Collections.emptyList());

        assertEquals(0, database.replayLineDao().countForChannel("CCTV-1"));
        assertEquals(1, database.replayLineDao().countForChannel("CCTV-2"));
    }
    @Test public void routeSelectionMatchesIspOrCdnAndRequiresScoreSevenWithTopTenLimit() {
        java.util.List<ReplayLineEntity> rows = new java.util.ArrayList<>();
        rows.add(new ReplayLineEntity("CCTV-1", "https://replay.invalid/isp",
                "telecom", 8000, "1080P", "h264", "aac", "", 8, "ready"));
        rows.add(new ReplayLineEntity("CCTV-1", "https://replay.invalid/cdn",
                "cdn", 8000, "1080P", "h264", "aac", "", 9, "ready"));
        rows.add(new ReplayLineEntity("CCTV-1", "https://replay.invalid/wrong-isp",
                "unicom", 8000, "1080P", "h264", "aac", "", 10, "ready"));
        rows.add(new ReplayLineEntity("CCTV-1", "https://replay.invalid/low-score",
                "telecom", 8000, "720P", "h264", "aac", "", 6, "ready"));
        for (int i = 0; i < 12; i++) {
            rows.add(new ReplayLineEntity("CCTV-1", "https://replay.invalid/top-" + i,
                    "telecom", 8000, "1080P", "h264", "aac", "", 7 + i, "ready"));
        }
        database.replayLineDao().replaceForChannel("CCTV-1", rows);

        java.util.List<ReplayLineEntity> selected =
                database.replayLineDao().getQualifiedForChannelAndIsp("CCTV-1", "telecom");

        assertEquals(10, selected.size());
        assertEquals(18, selected.get(0).score);
        assertTrue(selected.stream().allMatch(x ->
                ("telecom".equals(x.isp) || "cdn".equals(x.isp)) && x.score >= 7));
    }
    @Test public void secondaryReplayPoolIsBoundedToBestForty() {
        java.util.List<ReplayLineEntity> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 55; i++) {
            rows.add(new ReplayLineEntity("CCTV-1", "https://replay.invalid/" + i,
                    "other", 5000, "720P", "h264", "aac", "", i, "ready"));
        }
        database.replayLineDao().replaceForChannel("CCTV-1", rows);

        java.util.List<ReplayLineEntity> fallback =
                database.replayLineDao().getFallbackForChannel("CCTV-1");

        assertEquals(40, fallback.size());
        assertEquals(54, fallback.get(0).score);
        assertEquals(15, fallback.get(39).score);
    }
}
