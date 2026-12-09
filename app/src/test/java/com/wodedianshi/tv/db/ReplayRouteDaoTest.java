package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Exact provider-ID lookup must work even when a feed display alias differs. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReplayRouteDaoTest {
    @Test public void matchesReplayRouteByProviderIdentityWhenDisplayAliasDiffers() {
        Context context = ApplicationProvider.getApplicationContext();
        AppDatabase database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
        try {
            database.replayRouteDao().upsert(Collections.singletonList(
                    new ReplayRouteEntity("feed-a", "CCTV1综合", "cctv1.cn",
                            "https://archive.example/cctv1?begin=${utc:yyyyMMddHHmmss}",
                            "7", "mobile", "8M", "h264", "aac", "", "ready", 90, 1700000000000L)));

            assertEquals(1, database.replayRouteDao()
                    .forChannelKeys(Collections.singletonList("cctv1.cn")).size());
            assertEquals(1, database.replayRouteDao()
                    .forChannelKeys(Collections.singletonList("CCTV1综合")).size());
        } finally {
            database.close();
        }
    }
}
