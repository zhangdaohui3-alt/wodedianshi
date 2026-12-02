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

    private void addSource(String id, long now) {
        database.epgSourceDao().upsert(new EpgSourceEntity(id, id, "XMLTV_URL",
                "https://" + id + ".example/epg.xml", "Asia/Shanghai",
                true, 0, 60, 0L, 0L, "", now, now));
    }

    private EpgProgrammePolicy.Programme programme(String title, long start) {
        return new EpgProgrammePolicy.Programme(
                "cctv1", title, start, start + 600_000L, "央视", "");
    }

    @Test public void sharedProgrammeSurvivesDeletingOneOfItsSources() {
        long start = 1_800_000_000_000L;
        addSource("source-a", start);
        addSource("source-b", start);
        EpgProgrammePolicy.Programme shared = programme("晚间新闻", start);
        assertEquals(1, store.replaceSource("source-a", Collections.singletonList(shared), start));
        assertEquals(1, store.replaceSource("source-b", Collections.singletonList(shared), start + 1));
        assertEquals(2, database.epgProgrammeDao().countSourceContributions("source-a")
                + database.epgProgrammeDao().countSourceContributions("source-b"));

        assertEquals(1, database.epgSourceDao().deleteSourceAndCleanup("source-a"));
        assertEquals(1, store.getWindow("cctv1", start, start + 900_000L).size());
        assertEquals(1, database.epgProgrammeDao().countSourceContributions("source-b"));

        assertEquals(1, database.epgSourceDao().deleteSourceAndCleanup("source-b"));
        assertEquals(0, store.getWindow("cctv1", start, start + 900_000L).size());
    }

    @Test public void completeRefreshWithdrawsOnlyRetiredContributions() {
        long start = 1_800_000_000_000L;
        addSource("source-a", start);
        addSource("source-b", start);
        EpgProgrammePolicy.Programme retired = programme("旧节目", start);
        EpgProgrammePolicy.Programme retained = programme("新节目", start + 700_000L);
        store.replaceSource("source-a", Arrays.asList(retired, retained), start);
        store.replaceSource("source-b", Collections.singletonList(retired), start + 1);

        assertEquals(1, store.replaceSource("source-a",
                Collections.singletonList(retained), start + 2));
        List<EpgProgrammeEntity> afterRefresh =
                store.getWindow("cctv1", start, start + 1_500_000L);
        // "旧节目" remains because source-b still owns it; source-a's retired
        // contribution alone is withdrawn. "新节目" remains owned by source-a.
        assertEquals(2, afterRefresh.size());
        assertEquals("旧节目", afterRefresh.get(0).title);
        assertEquals("新节目", afterRefresh.get(1).title);
        assertEquals(1, database.epgProgrammeDao().countSourceContributions("source-b"));
        assertEquals(1, database.epgSourceDao().deleteSourceAndCleanup("source-b"));
        afterRefresh = store.getWindow("cctv1", start, start + 1_500_000L);
        assertEquals(1, afterRefresh.size());
        assertEquals("新节目", afterRefresh.get(0).title);
    }

    @Test public void updatingSourceMetadataDoesNotCascadeDeleteItsContributions() {
        long start = 1_800_000_000_000L;
        addSource("source-a", start);
        store.replaceSource("source-a",
                Collections.singletonList(programme("节目保留", start)), start + 1);

        database.epgSourceDao().upsert(new EpgSourceEntity(
                "source-a", "更新后的名称", "XMLTV_URL", "https://source-a.example/epg.xml",
                "Asia/Shanghai", true, 10, 120, start, start + 2, "", start, start + 2));

        assertEquals(1, database.epgProgrammeDao().countSourceContributions("source-a"));
        assertEquals(1, store.getWindow("cctv1", start, start + 900_000L).size());
    }

    @Test public void replayProgrammeIdsFollowTheSameSharedSourceOwnership() {
        long start = 1_800_000_000_000L;
        addSource("source-a", start);
        addSource("source-b", start);
        database.epgSourceDao().upsert(new EpgSourceEntity(
                "source-b", "source-b", "XMLTV_URL", "https://source-b.example/epg.xml",
                "Asia/Shanghai", true, 10, 60, 0L, 0L, "", start, start));
        EpgProgrammePolicy.Programme fromA = new EpgProgrammePolicy.Programme(
                "cctv1", "回看测试", start, start + 600_000L, "央视",
                "migu-catchup-v1", "programme-123");
        EpgProgrammePolicy.Programme fromB = new EpgProgrammePolicy.Programme(
                "cctv1", "回看测试", start, start + 600_000L, "央视",
                "migu-catchup-v1", "programme-456");

        store.replaceSource("source-a", Collections.singletonList(fromA), start);
        store.replaceSource("source-b", Collections.singletonList(fromB), start + 1);
        EpgProgrammeEntity row = store.getWindow("cctv1", start, start + 900_000L).get(0);
        assertEquals("programme-456", store.getProviderProgrammeId(row, "migu-catchup-v1"));

        database.epgSourceDao().deleteSourceAndCleanup("source-b");
        row = store.getWindow("cctv1", start, start + 900_000L).get(0);
        assertEquals("programme-123", store.getProviderProgrammeId(row, "migu-catchup-v1"));

        database.epgSourceDao().deleteSourceAndCleanup("source-a");
        assertEquals(0, store.getWindow("cctv1", start, start + 900_000L).size());
        assertEquals(null, database.epgProgrammeDao().getProviderProgrammeId(
                "migu-catchup-v1", "cctv1", start, "回看测试".toLowerCase(java.util.Locale.ROOT)));
    }

    @Test public void deletingSourceNeverDeletesLegacyUnattributedProgramme() {
        long start = 1_800_000_000_000L;
        addSource("source-a", start);
        EpgProgrammePolicy.Programme legacy = programme("历史节目", start);
        store.save(Collections.singletonList(legacy), start);
        store.replaceSource("source-a", Collections.singletonList(legacy), start + 1);

        assertEquals(1, database.epgSourceDao().deleteSourceAndCleanup("source-a"));
        assertEquals(1, store.getWindow("cctv1", start, start + 900_000L).size());
        assertEquals("历史节目", store.getWindow("cctv1", start, start + 900_000L).get(0).title);
    }

    @Test public void legacyImportProtectsProgrammePreviouslyOwnedByConfiguredSource() {
        long start = 1_800_000_000_000L;
        addSource("source-a", start);
        EpgProgrammePolicy.Programme shared = programme("历史节目补充", start);
        store.replaceSource("source-a", Collections.singletonList(shared), start);
        store.save(Collections.singletonList(shared), start + 1);

        database.epgSourceDao().deleteSourceAndCleanup("source-a");
        assertEquals(1, store.getWindow("cctv1", start, start + 900_000L).size());
        assertEquals("历史节目补充",
                store.getWindow("cctv1", start, start + 900_000L).get(0).title);
    }

    @Test public void invalidWindowsDoNotQueryDatabase() {
        assertEquals(0, store.getWindow("cctv1", 100L, 100L).size());
        assertEquals(0, store.save(Collections.<EpgProgrammePolicy.Programme>emptyList(), 1L));
        assertEquals(0, store.pruneExpired(0L));
    }

    @Test public void disabledSourceCannotSupplyPreferredReplayId() {
        long start = 1_800_000_000_000L;
        addSource("source-a", start);
        addSource("source-b", start);
        database.epgSourceDao().upsert(new EpgSourceEntity(
                "source-b", "source-b", "XMLTV_URL", "https://source-b.example/epg.xml",
                "Asia/Shanghai", true, 10, 60, 0L, 0L, "", start, start));
        EpgProgrammePolicy.Programme fromA = new EpgProgrammePolicy.Programme(
                "cctv1", "回看开关测试", start, start + 600_000L, "央视",
                "migu-catchup-v1", "programme-enabled");
        EpgProgrammePolicy.Programme fromB = new EpgProgrammePolicy.Programme(
                "cctv1", "回看开关测试", start, start + 600_000L, "央视",
                "migu-catchup-v1", "programme-disabled");
        store.replaceSource("source-a", Collections.singletonList(fromA), start);
        store.replaceSource("source-b", Collections.singletonList(fromB), start + 1);
        EpgProgrammeEntity row = store.getWindow("cctv1", start, start + 900_000L).get(0);
        assertEquals("programme-disabled", store.getProviderProgrammeId(row, "migu-catchup-v1"));

        database.epgSourceDao().setEnabled("source-b", false, start + 2);
        assertEquals("programme-enabled", store.getProviderProgrammeId(row, "migu-catchup-v1"));

        database.epgSourceDao().setEnabled("source-a", false, start + 3);
        assertEquals("", store.getProviderProgrammeId(row, "migu-catchup-v1"));
    }
}
