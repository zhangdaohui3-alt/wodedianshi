package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.wodedianshi.tv.db.AppDatabase;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Exercises the real CNTV JSON parser through Room and the metadata-only UI model. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CntvEpgRoomIntegrationTest {
    private static final String DATABASE_NAME = "mytv_catalogue_clean_v1.db";
    private Context context;

    @Before public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        resetRoomSingleton();
        context.deleteDatabase(DATABASE_NAME);
    }

    @After public void tearDown() throws Exception {
        resetRoomSingleton();
        context.deleteDatabase(DATABASE_NAME);
    }

    private static void resetRoomSingleton() throws Exception {
        Field field = RoomDatabaseProvider.class.getDeclaredField("instance");
        field.setAccessible(true);
        AppDatabase previous = (AppDatabase) field.get(null);
        if (previous != null) previous.close();
        field.set(null, null);
    }

    @Test public void parsesCntvListPersistsRoomRowsAndKeepsUnplayableProgrammeVisible() throws Exception {
        long start = 1800000000000L;
        String json = "{\"data\":{\"cctv1\":{\"list\":["
                + "{\"title\":\"新闻联播\",\"startTime\":1800000000,\"endTime\":1800001800},"
                + "{\"title\":\"天气预报\",\"startTime\":1800001800,\"endTime\":1800003600}"
                + "]}}}";
        List<EpgProgrammeEntity> parsed = MiguReplayEpgProvider.parseCntvResponse(
                json, "cctv1", "cntv-cctv1-feed", "room-cctv1", "cctv1.cn",
                start + 7200000L, start - 1L, start + 7200000L);
        assertEquals(2, parsed.size());

        ExecutorService databaseThread = Executors.newSingleThreadExecutor();
        try {
            Future<List<ReplayProgrammeCatalog.Programme>> result = databaseThread.submit(() -> {
                assertEquals(2, EpgProgrammeStore.upsertProviderProgrammes(context, parsed));
                List<EpgProgrammeEntity> stored = EpgProgrammeStore.readWindow(
                        context, "room-cctv1", start - 1L, start + 7200000L);
                assertEquals(2, stored.size());
                assertNotNull(stored.get(0));
                assertEquals("cntv-cctv1-feed", stored.get(0).feedId);
                assertEquals("cctv1.cn", stored.get(0).providerChannelId);
                List<ReplayProgrammeCatalog.Programme> displayRows =
                        ReplayProgrammeCatalog.resolveRows("room-cctv1", stored,
                                Collections.emptyList(), start + 7200000L);
                assertEquals(2, displayRows.size());
                assertEquals("新闻联播", displayRows.get(0).title);
                assertTrue(displayRows.get(0).routes.isEmpty());
                return displayRows;
            });
            List<ReplayProgrammeCatalog.Programme> displayed = result.get();
            assertEquals(2, displayed.size());
        } finally {
            databaseThread.shutdownNow();
        }
    }
}
