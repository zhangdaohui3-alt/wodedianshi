package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import androidx.room.Room;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** A catalogue remap removes only obsolete Migu rows for that canonical channel. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class EpgProgrammeDaoMiguRetentionTest {
    private static EpgProgrammeEntity row(String feedId, String channelId,
            String providerId, long start) {
        return new EpgProgrammeEntity(feedId, channelId, providerId,
                start, start + 1800000L, "节目", "", 1700000000000L);
    }

    @Test public void prunesSupersededMiguProgramIdsButKeepsActiveAndOtherProviders() {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        AppDatabase database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
        try {
            database.epgProgrammeDao().insertAll(Arrays.asList(
                    row("migu-migu-old-program", "channel-1", "CCTV1", 1700000000000L),
                    row("migu-migu-current-program", "channel-1", "CCTV1", 1700001800000L),
                    row("cntv-cctv1", "channel-1", "CCTV1", 1700003600000L),
                    row("migu-migu-other-channel", "channel-2", "CCTV2", 1700005400000L)));

            int removed = database.epgProgrammeDao().deleteObsoleteMiguFeeds(
                    "channel-1", Collections.singletonList("migu-migu-current-program"));

            assertEquals(1, removed);
            assertEquals(0, database.epgProgrammeDao().countForFeed("migu-migu-old-program"));
            assertEquals(1, database.epgProgrammeDao().countForFeed("migu-migu-current-program"));
            assertEquals(1, database.epgProgrammeDao().countForFeed("cntv-cctv1"));
            assertEquals(1, database.epgProgrammeDao().countForFeed("migu-migu-other-channel"));
        } finally {
            database.close();
        }
    }
}
