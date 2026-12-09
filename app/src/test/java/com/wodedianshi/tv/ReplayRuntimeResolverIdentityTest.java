package com.wodedianshi.tv;

import com.wodedianshi.tv.db.BackupSourceEntity;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayRuntimeResolverIdentityTest {
    @Test public void exactRouteTvgIdOverridesDifferentChannelLevelId() {
        BackupSourceEntity route=new BackupSourceEntity("channel-1",
                "https://live.example/cctv1.m3u8",0,"[\"china\"]",
                "shift","","7","playlist-1","provider-live-cctv1","CCTV-1");
        assertEquals("provider-live-cctv1",
                ReplayRuntimeResolver.exactLiveTvgId(route.tvgId,"legacy-channel-id"));
        assertTrue(ReplayRuntimeResolver.matchesExactLiveSource(route,
                "https://live.example/cctv1.m3u8","provider-live-cctv1","legacy-channel-id"));
        assertFalse(ReplayRuntimeResolver.matchesExactLiveSource(route,
                "https://live.example/cctv1.m3u8","legacy-channel-id","legacy-channel-id"));
    }

    @Test public void channelLevelTvgIdIsFallbackWhenExactRouteHasNoId() {
        BackupSourceEntity route=new BackupSourceEntity("channel-1",
                "https://live.example/cctv1.m3u8",0,"[\"china\"]",
                "","","","playlist-1","","CCTV-1");
        assertEquals("legacy-channel-id",
                ReplayRuntimeResolver.exactLiveTvgId(route.tvgId,"legacy-channel-id"));
        assertTrue(ReplayRuntimeResolver.matchesExactLiveSource(route,
                "https://live.example/cctv1.m3u8","legacy-channel-id","legacy-channel-id"));
    }

    @Test public void refusesChangedUrlOrUnidentifiedLiveRoute() {
        BackupSourceEntity route=new BackupSourceEntity("channel-1",
                "https://live.example/cctv1.m3u8",0,"[\"china\"]",
                "shift","","7","playlist-1","provider-live-cctv1","CCTV-1");
        assertFalse(ReplayRuntimeResolver.matchesExactLiveSource(route,
                "https://other.example/cctv1.m3u8","provider-live-cctv1",""));
        assertFalse(ReplayRuntimeResolver.matchesExactLiveSource(route,
                "https://live.example/cctv1.m3u8","",""));
    }
}
