package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import android.content.Context;
import androidx.room.Room;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class EpgSourceStoreTest {
    private AppDatabase database;
    private EpgSourceStore store;

    @Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
        store = new EpgSourceStore(database.epgSourceDao());
    }

    @After public void tearDown() {
        if (database != null) database.close();
    }

    @Test public void addsUpdatesAndDisablesSourceWithoutChangingItsIdentity() {
        EpgSourceEntity first = store.addOrUpdate("中国节目单", EpgSourceStore.TYPE_XMLTV_URL,
                "https://epg.example/guide.xml", true, 10, 360, 1_800_000_000_000L);
        EpgSourceEntity updated = store.addOrUpdate("中国节目表", EpgSourceStore.TYPE_XMLTV_URL,
                "https://epg.example/guide.xml", true, 20, 720, 1_800_000_100_000L);
        assertEquals(first.sourceId, updated.sourceId);
        assertEquals(1, store.getAll().size());
        assertEquals("中国节目表", store.getAll().get(0).displayName);
        assertEquals(EpgSourceStore.CHINA_TIME_ZONE, updated.timeZoneId);
        assertTrue(store.setEnabled(updated.sourceId, false, 1_800_000_200_000L));
        assertTrue(store.getEnabled().isEmpty());
        assertTrue(store.delete(updated.sourceId));
        assertTrue(store.getAll().isEmpty());
    }

    @Test public void periodicRefreshSelectionHonorsEachFeedsOwnInterval() {
        long base = 1_800_000_000_000L;
        EpgSourceEntity hourly = store.addOrUpdate("每小时", EpgSourceStore.TYPE_XMLTV_URL,
                "https://epg.example/hourly.xml", true, 10, 60, base);
        EpgSourceEntity sixHourly = store.addOrUpdate("每六小时", EpgSourceStore.TYPE_XMLTV_URL,
                "https://epg.example/six-hourly.xml", true, 20, 360, base);
        assertEquals(2, store.getDueEnabled(base).size());
        assertTrue(store.recordRefresh(hourly.sourceId, base, base, "", base));
        assertTrue(store.recordRefresh(sixHourly.sourceId, base, base, "", base));
        assertEquals(1, store.getDueEnabled(base + 2L * 60L * 60L * 1000L).size());
        assertEquals(sixHourly.sourceId,
                store.getDueEnabled(base + 2L * 60L * 60L * 1000L).get(0).sourceId);
        assertEquals(2, store.getDueEnabled(base + 6L * 60L * 60L * 1000L).size());
    }

    @Test public void rejectsUnsafeOrUnsupportedSourceAddressesAndRefreshIntervals() {
        assertRejected("file:///etc/passwd", EpgSourceStore.TYPE_XMLTV_URL, 360);
        assertRejected("https://user:password@example.com/epg.xml", EpgSourceStore.TYPE_XMLTV_URL, 360);
        assertRejected("javascript:alert(1)", EpgSourceStore.TYPE_XMLTV_URL, 360);
        assertRejected("content://provider/document/1", EpgSourceStore.TYPE_LOCAL_URI, 5);
        assertRejected("https://example.com/epg.xml", "UNKNOWN", 360);
    }

    @Test public void acceptsSystemGrantedLocalDocumentUri() {
        EpgSourceEntity row = store.addOrUpdate("本地节目单", EpgSourceStore.TYPE_LOCAL_URI,
                "content://com.android.providers.downloads.documents/document/42",
                true, 0, 1440, 1_800_000_000_000L);
        assertEquals(EpgSourceStore.TYPE_LOCAL_URI, row.sourceType);
        assertNotEquals("", row.sourceId);
    }

    private static void assertRejected(String uri, String type, int interval) {
        boolean rejected = false;
        try {
            EpgSourceStore.validate("测试源", type, uri, interval, 1_800_000_000_000L);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assertTrue("Expected invalid EPG source to be rejected: " + uri, rejected);
    }
}
