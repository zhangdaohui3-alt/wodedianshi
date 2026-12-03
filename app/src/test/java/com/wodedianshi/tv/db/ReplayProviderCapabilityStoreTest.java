package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.room.Room;
import com.wodedianshi.tv.ReplayCapabilityPolicy;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReplayProviderCapabilityStoreTest {
    private AppDatabase database;
    private ReplayProviderCapabilityStore store;

    @Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries().build();
        store = new ReplayProviderCapabilityStore(database.replayProviderCapabilityDao());
    }

    @After public void tearDown() {
        if (database != null) database.close();
    }

    @Test public void persistsExplicitProviderResolverAndRetentionSeparatelyFromEpg() {
        store.put("provider-a", "channel-1", "resolver-x", 86_400_000L,
                true, 20, 1_800_000_000_000L);
        store.put("provider-b", "channel-1", "resolver-y", 43_200_000L,
                true, 10, 1_800_000_000_000L);

        assertEquals(2, store.getForChannel("channel-1").size());
        assertEquals("provider-a", store.getForChannel("channel-1").get(0).providerId);
        assertEquals("resolver-x", store.getForChannel("channel-1").get(0).resolverId);
        assertEquals(86_400_000L, store.getForChannel("channel-1").get(0).retentionMillis);
        assertEquals(2, store.getEnabledConfigurations("channel-1").size());
        assertTrue(store.setEnabled("provider-a", "channel-1", false, 1_800_000_100_000L));
        assertEquals(ReplayCapabilityPolicy.Status.UNKNOWN_OR_DISABLED,
                store.getForChannel("channel-1").get(0).status);
        assertEquals(1, store.getEnabledConfigurations("channel-1").size());
        assertTrue(store.delete("provider-b", "channel-1"));
        assertEquals(1, store.getForChannel("channel-1").size());
    }

    @Test public void missingCapabilityRemainsMissingAndIsNeverInferredFromEpg() {
        assertTrue(store.getForChannel("epg-channel-without-replay-config").isEmpty());
        assertTrue(store.getEnabledConfigurations("epg-channel-without-replay-config").isEmpty());
    }

    @Test public void rejectsIncompleteEnabledConfiguration() {
        assertRejected("", "channel-1", "resolver-x", 60_000L);
        assertRejected("provider-a", "channel-1", "", 60_000L);
        assertRejected("provider-a", "channel-1", "resolver-x", 0L);
        assertFalse(store.setEnabled("not-configured", "channel-1", true, 1_800_000_000_000L));
    }

    private void assertRejected(String provider, String channel, String resolver, long retention) {
        boolean rejected = false;
        try {
            store.put(provider, channel, resolver, retention, true, 0, 1_800_000_000_000L);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assertTrue("Expected invalid replay capability to be rejected", rejected);
    }
}
