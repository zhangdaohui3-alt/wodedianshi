package com.wodedianshi.tv.db;

import android.content.Context;
import androidx.room.Room;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReplayEpgProgrammeDaoTest {
    private AppDatabase database;

    @Before public void setUp() {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
    }

    @After public void tearDown() {
        if (database != null) database.close();
    }

    @Test public void storesProviderReplayEpgSeparatelyAndQueriesByTimeWindow() {
        ReplayEpgProgrammeEntity first = new ReplayEpgProgrammeEntity(
                "provider-feed", "channel-1", "cctv1", 100, 200,
                "新闻联播", "archive/a", "1", 300);
        ReplayEpgProgrammeEntity second = new ReplayEpgProgrammeEntity(
                "provider-feed", "channel-1", "cctv1", 200, 300,
                "天气预报", "archive/b", "1", 300);
        database.replayEpgProgrammeDao().replaceForChannel(
                "provider-feed", "channel-1", Arrays.asList(first, second));

        assertEquals(2, database.replayEpgProgrammeDao()
                .getForChannelWindow("channel-1", 150, 250).size());
        assertEquals(0, database.epgProgrammeDao().getForChannelWindow(
                "channel-1", 150000, 250000).size());
    }

    @Test public void replacingOneProviderFeedDoesNotDeleteAnotherFeed() {
        ReplayEpgProgrammeEntity a = new ReplayEpgProgrammeEntity(
                "feed-a", "channel-1", "cctv1", 100, 200, "A", "", "", 300);
        ReplayEpgProgrammeEntity b = new ReplayEpgProgrammeEntity(
                "feed-b", "channel-1", "cctv1", 100, 200, "B", "", "", 300);
        database.replayEpgProgrammeDao().replaceForChannel(
                "feed-a", "channel-1", Collections.singletonList(a));
        database.replayEpgProgrammeDao().replaceForChannel(
                "feed-b", "channel-1", Collections.singletonList(b));
        database.replayEpgProgrammeDao().replaceForChannel(
                "feed-a", "channel-1", Collections.emptyList());

        assertEquals(0, database.replayEpgProgrammeDao().countForChannel("feed-a", "channel-1"));
        assertEquals(1, database.replayEpgProgrammeDao().countForChannel("feed-b", "channel-1"));
    }
}
