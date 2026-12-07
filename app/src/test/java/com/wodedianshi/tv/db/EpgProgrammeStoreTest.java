package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.content.Context;
import androidx.room.Room;
import org.robolectric.RuntimeEnvironment;
import com.wodedianshi.tv.EpgProgrammePolicy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class EpgProgrammeStoreTest {
    private AppDatabase database;
    private EpgProgrammeStore store;

    @Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
        store = new EpgProgrammeStore(database.epgProgrammeDao());
    }

    @After public void tearDown() {
        if (database != null) database.close();
    }

    @Test public void storesOneTimelineRowAndIndependentProviderProgrammeIds() {
        long start = 1_800_000_000_000L;
        EpgProgrammePolicy.Programme providerA = new EpgProgrammePolicy.Programme(
                "cctv1", "晚间新闻", start, start + 1800_000L, "央视", "provider-a", "a-123");
        EpgProgrammePolicy.Programme providerB = new EpgProgrammePolicy.Programme(
                "cctv1", "晚间新闻", start, start + 1800_000L, "央视新闻", "provider-b", "b-987");

        // Different feeds commonly arrive in separate refreshes. Enriching the
        // same programme later must not erase the first provider's replay ID.
        assertEquals(1, store.save(Collections.singletonList(providerA), start + 10L));
        assertEquals(1, store.save(Collections.singletonList(providerB), start + 20L));
        List<EpgProgrammeEntity> rows = store.getWindow("cctv1", start, start + 3600_000L);
        assertEquals(1, rows.size());
        assertEquals("晚间新闻", rows.get(0).title);
        assertEquals("a-123", store.getProviderProgrammeId(rows.get(0), "provider-a"));
        assertEquals("b-987", store.getProviderProgrammeId(rows.get(0), "provider-b"));
        assertEquals("", store.getProviderProgrammeId(rows.get(0), "provider-c"));
    }

    @Test public void pruningProgrammeCascadesProviderIds() {
        long start = 1_800_000_000_000L;
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "cctv1", "新闻", start, start + 600_000L, "", "provider-a", "a-1");
        store.save(Collections.singletonList(programme), start);
        EpgProgrammeEntity row = store.getWindow("cctv1", start, start + 1_000_000L).get(0);
        assertNotNull(database.epgProgrammeDao().getProviderProgrammeId(
                "provider-a", row.channelId, row.startMillis, row.titleKey));

        assertEquals(1, store.pruneExpired(start + 700_000L));
        assertNull(database.epgProgrammeDao().getProviderProgrammeId(
                "provider-a", row.channelId, row.startMillis, row.titleKey));
    }

    @Test public void runtimeWindowProjectionReassemblesProviderSpecificReplayIds() {
        long start = 1_800_000_000_000L;
        EpgProgrammePolicy.Programme providerA = new EpgProgrammePolicy.Programme(
                "cctv1", "晚间新闻", start, start + 1800_000L, "央视", "provider-a", "a-123");
        EpgProgrammePolicy.Programme providerB = new EpgProgrammePolicy.Programme(
                "cctv1", "晚间新闻", start, start + 1800_000L, "央视新闻", "provider-b", "b-987");
        store.save(Arrays.asList(providerA, providerB), start + 10L);

        List<EpgProgrammePolicy.Programme> runtime =
                store.getWindowWithProviderIds("cctv1", start, start + 3600_000L);

        assertEquals(1, runtime.size());
        assertEquals("a-123", runtime.get(0).providerProgrammeIdFor("provider-a"));
        assertEquals("b-987", runtime.get(0).providerProgrammeIdFor("provider-b"));
        assertEquals("", runtime.get(0).providerProgrammeIdFor("provider-c"));
    }

    @Test public void runtimeWindowProjectionKeepsProgrammeWithoutReplayIdentity() {
        long start = 1_800_000_000_000L;
        EpgProgrammePolicy.Programme xmltvOnly = new EpgProgrammePolicy.Programme(
                "cctv1", "天气预报", start, start + 600_000L, "普通节目单", "");
        store.save(Collections.singletonList(xmltvOnly), start + 10L);

        List<EpgProgrammePolicy.Programme> runtime =
                store.getWindowWithProviderIds("cctv1", start, start + 3600_000L);

        assertEquals(1, runtime.size());
        assertEquals("天气预报", runtime.get(0).title);
        assertEquals("", runtime.get(0).providerProgrammeIdFor("provider-a"));
    }

    @Test public void invalidWindowsDoNotQueryDatabase() {
        assertEquals(0, store.getWindow("cctv1", 100L, 100L).size());
        assertEquals(0, store.save(Collections.<EpgProgrammePolicy.Programme>emptyList(), 1L));
        assertEquals(0, store.pruneExpired(0L));
    }
}
