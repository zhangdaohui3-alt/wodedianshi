package com.wodedianshi.tv.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.room.Room;
import com.wodedianshi.tv.EpgProgrammePolicy;
import com.wodedianshi.tv.M3uCatchupProviderResolver;
import com.wodedianshi.tv.ReplayCapabilityPolicy;
import com.wodedianshi.tv.ReplayProviderFailoverPlan;
import com.wodedianshi.tv.ReplayProviderResolverRegistry;
import com.wodedianshi.tv.ReplayResolutionCoordinator;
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
        assertEquals("provider-b", store.getForChannel("channel-1").get(0).providerId);
        assertEquals("resolver-y", store.getForChannel("channel-1").get(0).resolverId);
        assertEquals(43_200_000L, store.getForChannel("channel-1").get(0).retentionMillis);
        assertEquals(2, store.getEnabledConfigurations("channel-1").size());
        assertEquals("provider-b", store.getEnabledConfigurations("channel-1").get(0).providerId);
        assertTrue(store.setEnabled("provider-a", "channel-1", false, 1_800_000_100_000L));
        assertEquals(ReplayCapabilityPolicy.Status.UNKNOWN_OR_DISABLED,
                store.getForChannel("channel-1").get(1).status);
        assertEquals(1, store.getEnabledConfigurations("channel-1").size());
        assertTrue(store.delete("provider-b", "channel-1"));
        assertEquals(1, store.getForChannel("channel-1").size());
    }

    @Test public void mapsPersistedProviderIdsAndResolverIdsWithoutConflatingThem() {
        store.put("epg-provider", "channel-2", "http-api-resolver", 86_400_000L,
                true, 3, 1_800_000_000_000L);
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "channel-2", "Evening News", 1_799_999_000_000L, 1_800_000_100_000L,
                "", "epg-provider", "programme-987");

        assertEquals(1, store.getEligibleForProgramme(programme, 1_800_000_000_000L).size());
        assertEquals("epg-provider",
                store.getEligibleForProgramme(programme, 1_800_000_000_000L).get(0).providerId);
        assertEquals("http-api-resolver",
                store.getEligibleForProgramme(programme, 1_800_000_000_000L).get(0).resolverId);
        assertEquals("programme-987",
                store.getEligibleForProgramme(programme, 1_800_000_000_000L).get(0).programmeId);
        assertTrue(store.getEligibleForProgramme(new EpgProgrammePolicy.Programme(
                "channel-2", "Evening News", 1_799_999_000_000L, 1_800_000_100_000L,
                "", "different-provider", "other-id"), 1_800_000_000_000L).isEmpty());
    }

    @Test public void failoverInputsRespectLowerPriorityFirstPolicy() {
        store.put("later", "channel-3", "resolver-later", 60_000L,
                true, 9, 1_800_000_000_000L);
        store.put("first", "channel-3", "resolver-first", 60_000L,
                true, 1, 1_800_000_000_000L);
        ReplayProviderFailoverPlan.Plan plan = ReplayProviderFailoverPlan.create(
                store.getFailoverCandidates("channel-3"), 1_800_000_000_000L,
                null, 3);
        assertEquals("first", plan.providerIds.get(0));
        assertEquals("later", plan.providerIds.get(1));
    }

    @Test public void coordinatorResolvesPersistedProviderIdentityThroughSeparateResolverId() {
        store.put("epg-provider", "channel-4", "http-api-resolver", 86_400_000L,
                true, 1, 1_800_000_000_000L);
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "channel-4", "Late News", 1_799_999_000_000L, 1_800_000_100_000L,
                "", "epg-provider", "source-programme-42");
        ReplayProviderResolverRegistry registry = new ReplayProviderResolverRegistry(
                java.util.Collections.singletonList(new ReplayProviderResolverRegistry.ProviderResolver() {
                    @Override public String resolverId() { return "http-api-resolver"; }
                    @Override public String resolve(com.wodedianshi.tv.ReplayRequestPolicy.Request request) {
                        assertEquals("http-api-resolver", request.resolverId);
                        assertEquals("source-programme-42", request.programmeId);
                        assertEquals(1_799_999_000_000L, request.programmeStartMillis);
                        assertEquals(1_800_000_100_000L, request.programmeEndMillis);
                        assertEquals(1_799_999_000_000L, request.requestStartMillis);
                        assertEquals(1_800_000_000_000L, request.requestEndMillis);
                        return "https://media.example/replay/42.m3u8";
                    }
                }));
        ReplayResolutionCoordinator coordinator = new ReplayResolutionCoordinator(registry,
                new ReplayResolutionCoordinator.Clock() {
                    @Override public long nowMillis() { return 1_800_000_000_000L; }
                });

        ReplayResolutionCoordinator.Result result = coordinator.resolveProgramme(
                programme, store, null, 3, 30_000L, null);
        assertTrue(result.isResolved());
        assertEquals("epg-provider", result.providerId);
        assertEquals("https://media.example/replay/42.m3u8", result.endpoint);
    }

    @Test public void m3uCapabilityRequiresAndPersistsExplicitPlaylistSourceMapping() {
        ReplayProviderCapabilityEntity row = store.put("epg-provider-m3u", "channel-m3u",
                "builtin.cn.cctv", M3uCatchupProviderResolver.RESOLVER_ID,
                86_400_000L, true, 1, 1_800_000_000_000L);
        assertEquals("builtin.cn.cctv", row.playlistSourceId);
        assertEquals("builtin.cn.cctv",
                store.getEnabledConfigurations("channel-m3u").get(0).playlistSourceId);

        boolean rejected = false;
        try {
            store.put("epg-provider-no-map", "channel-m3u",
                    M3uCatchupProviderResolver.RESOLVER_ID, 86_400_000L,
                    true, 1, 1_800_000_000_000L);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assertTrue("Enabled M3U replay must not exist without a playlist mapping", rejected);
    }

    @Test public void explicitM3uSourceMappingMakesTimeWindowProgrammeEligibleWithoutEpisodeId(){
        store.put("xmltv-source-id","channel-time-template","builtin.feed.one",
                M3uCatchupProviderResolver.RESOLVER_ID,86_400_000L,true,1,1_800_000_000_000L);
        EpgProgrammePolicy.Programme programme=new EpgProgrammePolicy.Programme(
                "channel-time-template","Evening News",1_799_999_000_000L,
                1_800_000_100_000L,"","");
        java.util.List<com.wodedianshi.tv.ReplayProgrammeEligibility.Eligible> eligible=
                store.getEligibleForProgramme(programme,1_800_000_000_000L);
        assertEquals(1,eligible.size());
        assertEquals("xmltv-source-id",eligible.get(0).providerId);
        assertEquals("xmltv:channel-time-template|1799999000000|evening news",
                eligible.get(0).programmeId);
    }

    @Test public void legacyM3uCapabilityWithoutMappingIsNotEligibleOrEnableable() {
        store.put("legacy-epg-provider", "legacy-channel",
                M3uCatchupProviderResolver.RESOLVER_ID, 86_400_000L,
                false, 1, 1_800_000_000_000L);
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "legacy-channel", "News", 1_799_999_000_000L, 1_800_000_100_000L,
                "", "legacy-epg-provider", "programme-legacy");
        assertTrue(store.getEligibleForProgramme(programme, 1_800_000_000_000L).isEmpty());
        assertFalse(store.setEnabled("legacy-epg-provider", "legacy-channel",
                true, 1_800_000_100_000L));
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
