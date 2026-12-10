package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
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

/** Verifies provider-owned CNTV/Migu EPG rows really cross the Room store boundary. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class EpgProgrammeStoreTest {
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

    @Test public void upsertsProviderProgrammeAndReadsItBackFromRoomWindow() throws Exception {
        final long start = 1800000000000L;
        final EpgProgrammeEntity row = new EpgProgrammeEntity(
                "cntv-cctv1-feed", "room-cctv1", "cctv1.cn",
                start, start + 1800000L, "新闻联播", "", start + 3600000L);
        ExecutorService databaseThread = Executors.newSingleThreadExecutor();
        try {
            Future<Void> result = databaseThread.submit(() -> {
                assertEquals(1, EpgProgrammeStore.upsertProviderProgrammes(
                        context, Collections.singletonList(row)));
                List<EpgProgrammeEntity> stored = EpgProgrammeStore.readWindow(
                        context, "room-cctv1", start - 1L, start + 1800001L);
                assertEquals(1, stored.size());
                EpgProgrammeEntity actual = stored.get(0);
                assertNotNull(actual);
                assertEquals("cntv-cctv1-feed", actual.feedId);
                assertEquals("room-cctv1", actual.channelId);
                assertEquals("cctv1.cn", actual.providerChannelId);
                assertEquals("新闻联播", actual.title);
                assertEquals(start, actual.startMillis);
                assertEquals(start + 1800000L, actual.endMillis);
                return null;
            });
            result.get();
        } finally {
            databaseThread.shutdownNow();
        }
    }
}
