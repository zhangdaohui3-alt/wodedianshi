package com.wodedianshi.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.wodedianshi.tv.db.AppDatabase;
import com.wodedianshi.tv.db.CategoryEntity;
import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import java.lang.reflect.Field;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Opt-in live integration probe for the production CNTV -> parser -> Room path.
 * This validates EPG persistence only; it does not claim that CNTV supplies a
 * catch-up media URL or that any replay segment can be played.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CntvLiveEpgRoomProbeTest {
    private static final String DATABASE_NAME = "mytv_catalogue_clean_v1.db";
    private Context context;

    @Before public void setUp() throws Exception {
        Assume.assumeTrue("Live CNTV probe is opt-in",
                "true".equalsIgnoreCase(System.getenv("MYTV_CNTV_LIVE_PROBE")));
        context = RuntimeEnvironment.getApplication();
        resetRoomSingleton();
        context.deleteDatabase(DATABASE_NAME);
        context.getSharedPreferences("mytv", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @After public void tearDown() throws Exception {
        if (context != null) {
            resetRoomSingleton();
            context.deleteDatabase(DATABASE_NAME);
            context.getSharedPreferences("mytv", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    private static void resetRoomSingleton() throws Exception {
        Field field = RoomDatabaseProvider.class.getDeclaredField("instance");
        field.setAccessible(true);
        AppDatabase previous = (AppDatabase) field.get(null);
        if (previous != null) previous.close();
        field.set(null, null);
    }

    @Test public void liveCctv1ProgrammeRowsPassThroughProductionProviderAndRoom() throws Exception {
        Calendar start = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"));
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        long windowStart = start.getTimeInMillis();
        long windowEnd = windowStart + 12L * 60L * 60L * 1000L;
        long now = System.currentTimeMillis();

        ExecutorService databaseThread = Executors.newSingleThreadExecutor();
        try {
            Future<List<EpgProgrammeEntity>> result = databaseThread.submit(() -> {
                AppDatabase database = RoomDatabaseProvider.get(context);
                database.channelDao().insertCategory(new CategoryEntity("live-probe",
                        "Live probe", 0));
                database.channelDao().insertChannels(Collections.singletonList(
                        new ChannelEntity("room-cctv1-live-probe", "CCTV-1|live-probe",
                                "CCTV-1 综合", "", "央视", "live-probe", "cctv1",
                                "CCTV-1", "[]", 0, 0)));

                int published = MiguReplayEpgProvider.refreshWindow(context,
                        "room-cctv1-live-probe", Collections.emptyList(),
                        windowStart, windowEnd, now);
                List<EpgProgrammeEntity> rows = EpgProgrammeStore.readWindow(context,
                        "room-cctv1-live-probe", windowStart, windowEnd);
                System.out.println("CNTV_CCTV1_ROOM_RESULT published=" + published
                        + " roomRows=" + rows.size()
                        + " providerIds=" + (rows.isEmpty() ? "[]" : rows.get(0).providerChannelId));
                assertTrue("Production CNTV provider should publish live CCTV-1 EPG rows",
                        published > 0);
                assertFalse("Room should contain at least one persisted CCTV-1 programme",
                        rows.isEmpty());
                for (EpgProgrammeEntity row : rows) {
                    assertTrue("Rows must retain canonical channel identity",
                            "room-cctv1-live-probe".equals(row.channelId));
                    assertTrue("Rows must retain provider TVG identity",
                            "cctv1".equals(row.providerChannelId));
                }
                return rows;
            });
            assertFalse(result.get(50L, TimeUnit.SECONDS).isEmpty());
        } finally {
            databaseThread.shutdownNow();
        }
    }
}
