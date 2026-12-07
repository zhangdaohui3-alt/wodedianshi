package com.wodedianshi.tv.db;

import com.wodedianshi.tv.M3uCatchupProviderResolver;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class RoomM3uCatchupSourceLookupTest {
    private static final String PROVIDER = "epg-provider-a";
    private static final String CHANNEL = "channel-1";
    private static final String SOURCE = "builtin.cn.cctv";

    private static ReplayProviderCapabilityDao capabilityDao(ReplayProviderCapabilityEntity row) {
        return (ReplayProviderCapabilityDao) Proxy.newProxyInstance(
                ReplayProviderCapabilityDao.class.getClassLoader(),
                new Class<?>[]{ReplayProviderCapabilityDao.class}, (proxy, method, args) -> {
                    if ("get".equals(method.getName())) {
                        return row != null && PROVIDER.equals(args[0]) && CHANNEL.equals(args[1])
                                ? row : null;
                    }
                    throw new AssertionError("Unexpected capability DAO call: " + method.getName());
                });
    }

    private static ChannelDao channelDao(List<BackupSourceEntity> rows) {
        return (ChannelDao) Proxy.newProxyInstance(ChannelDao.class.getClassLoader(),
                new Class<?>[]{ChannelDao.class}, (proxy, method, args) -> {
                    if ("getBackupSourcesForChannel".equals(method.getName())) {
                        assertEquals(CHANNEL, args[0]);
                        return rows;
                    }
                    throw new AssertionError("Unexpected channel DAO call: " + method.getName());
                });
    }

    private static ReplayProviderCapabilityEntity capability(boolean enabled, String sourceId,
            String resolverId) {
        return new ReplayProviderCapabilityEntity(PROVIDER, CHANNEL, sourceId, resolverId,
                86_400_000L, enabled, 1, 1_800_000_000_000L);
    }

    private static BackupSourceEntity source(String url, String sourceId, String mode, String template) {
        return new BackupSourceEntity(CHANNEL, url, 0, "[]", mode, template, "7", sourceId);
    }

    @Test public void resolvesOnlyTheOneRouteOwnedByMappedPlaylist() {
        RoomM3uCatchupSourceLookup lookup = new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(true, SOURCE, M3uCatchupProviderResolver.RESOLVER_ID)),
                channelDao(Arrays.asList(
                        source("https://other.example/live.m3u8", "builtin.cn.province",
                                "append", "utc={utc}"),
                        source("https://cctv.example/live.m3u8", SOURCE,
                                "append", "utc={utc}&duration={duration}"))));
        M3uCatchupProviderResolver.ChannelSource found = lookup.find(PROVIDER, CHANNEL);
        assertNotNull(found);
        assertEquals("https://cctv.example/live.m3u8", found.liveUrl);
        assertEquals("utc={utc}&duration={duration}", found.catchupSource);
        assertEquals("7", found.catchupDays);
    }

    @Test public void returnsStoredCatchupCorrectionWithExactRoute() {
        BackupSourceEntity corrected = new BackupSourceEntity(CHANNEL,
                "https://cctv.example/live.m3u8", 0, "[]", "append", "utc={utc}",
                "7", "-4.0", SOURCE);
        RoomM3uCatchupSourceLookup lookup = new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(true, SOURCE, M3uCatchupProviderResolver.RESOLVER_ID)),
                channelDao(Collections.singletonList(corrected)));
        M3uCatchupProviderResolver.ChannelSource found = lookup.find(PROVIDER, CHANNEL);
        assertNotNull(found);
        assertEquals("-4.0", found.catchupCorrection);
        assertEquals("7", found.catchupDays);
    }

    @Test public void missingCapabilityOrPlaylistIdentityFailsClosed() {
        assertNull(new RoomM3uCatchupSourceLookup(capabilityDao(null),
                channelDao(Collections.singletonList(source("https://x.example/live.m3u8",
                        SOURCE, "append", "utc={utc}")))).find(PROVIDER, CHANNEL));
        assertNull(new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(true, "", M3uCatchupProviderResolver.RESOLVER_ID)),
                channelDao(Collections.singletonList(source("https://x.example/live.m3u8",
                        SOURCE, "append", "utc={utc}")))).find(PROVIDER, CHANNEL));
    }

    @Test public void duplicateRoutesWithinMappedPlaylistAreAmbiguous() {
        RoomM3uCatchupSourceLookup lookup = new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(true, SOURCE, M3uCatchupProviderResolver.RESOLVER_ID)),
                channelDao(Arrays.asList(
                        source("https://one.example/live.m3u8", SOURCE, "append", "utc={utc}"),
                        source("https://two.example/live.m3u8", SOURCE, "append", "utc={utc}"))));
        assertNull(lookup.find(PROVIDER, CHANNEL));
    }

    @Test public void disabledOrWrongResolverCapabilityCannotResolveM3uRoute() {
        List<BackupSourceEntity> rows = Collections.singletonList(
                source("https://x.example/live.m3u8", SOURCE, "append", "utc={utc}"));
        assertNull(new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(false, SOURCE, M3uCatchupProviderResolver.RESOLVER_ID)),
                channelDao(rows)).find(PROVIDER, CHANNEL));
        assertNull(new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(true, SOURCE, "different-resolver")),
                channelDao(rows)).find(PROVIDER, CHANNEL));
    }

    @Test public void missingCatchupTemplateIsNotAdvertisedAsReplay() {
        RoomM3uCatchupSourceLookup lookup = new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(true, SOURCE, M3uCatchupProviderResolver.RESOLVER_ID)),
                channelDao(Collections.singletonList(
                        source("https://x.example/live.m3u8", SOURCE, "", ""))));
        assertNull(lookup.find(PROVIDER, CHANNEL));
    }

    @Test public void ambiguousPlaylistIdentityCannotResolveAnyRoute(){
        RoomM3uCatchupSourceLookup lookup=new RoomM3uCatchupSourceLookup(
                capabilityDao(capability(true,com.wodedianshi.tv.PlaylistSourceIdentityPolicy.AMBIGUOUS_ID,
                        M3uCatchupProviderResolver.RESOLVER_ID)),
                channelDao(Collections.singletonList(source("https://x.example/live.m3u8",
                        com.wodedianshi.tv.PlaylistSourceIdentityPolicy.AMBIGUOUS_ID,
                        "append","utc={utc}"))));
        assertNull(lookup.find(PROVIDER,CHANNEL));
    }

    @Test public void generatedCatchupModesDoNotRequireExplicitTemplate() {
        String[] modes = {"shift", "flussonic", "flussonic-hls", "flussonic-ts", "fs"};
        for (String mode : modes) {
            RoomM3uCatchupSourceLookup lookup = new RoomM3uCatchupSourceLookup(
                    capabilityDao(capability(true, SOURCE, M3uCatchupProviderResolver.RESOLVER_ID)),
                    channelDao(Collections.singletonList(
                            source("https://archive.example/live/index.m3u8", SOURCE, mode, ""))));
            M3uCatchupProviderResolver.ChannelSource found = lookup.find(PROVIDER, CHANNEL);
            assertNotNull("Generated mode should pass lookup: " + mode, found);
            assertEquals(mode, found.catchupMode);
            assertEquals("", found.catchupSource);
        }
    }

}
