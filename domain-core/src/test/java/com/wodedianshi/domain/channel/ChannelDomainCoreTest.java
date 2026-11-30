package com.wodedianshi.domain.channel;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChannelDomainCoreTest {
    @Test public void canonicalBroadcasterIdentityWins() {
        assertEquals("CCTV-1|cctv",
                ChannelIdentityPolicy.identity("CCTV-1", "CCTV1", "fallback"));
        assertEquals("湖南卫视|satellite",
                ChannelIdentityPolicy.identity("湖南卫视", "HunanTV", "fallback"));
    }

    @Test public void cityStationIdentityRequiresSpecificUnambiguousEvidence() {
        assertEquals("local:广东|深圳|深圳都市频道",
                ChannelIdentityPolicy.localStationIdentity("深圳都市频道", ""));
        assertEquals("",
                ChannelIdentityPolicy.localStationIdentity("深圳广州新闻频道", ""));
        assertEquals("",
                ChannelIdentityPolicy.localStationIdentity("福州综合频道", ""));
    }

    @Test public void providerTvgIdsAreNormalizedAndWeakIdsRejected() {
        assertEquals("fjtv.fuzhou", ChannelIdentityPolicy.normalizeTvgId(" FJTV.FUZHOU "));
        assertEquals("", ChannelIdentityPolicy.normalizeTvgId("101"));
        assertEquals("", ChannelIdentityPolicy.normalizeTvgId("abc"));
    }

    @Test public void stableKeysKeepVersionedPersistentFormat() {
        String first = StableKey.channelIdentity("CCTV-1|cctv");
        String second = StableKey.channelIdentity("CCTV-1|cctv");
        assertEquals(first, second);
        assertTrue(first.startsWith("v2:"));
        assertEquals(67, first.length());
        assertEquals(StableKey.url("https://example.test/live"),
                StableKey.url("https://example.test/live"));
    }

    @Test public void channelNamePolicyIsAvailableWithoutAndroidRuntime() {
        assertEquals("广东", ChannelNamePolicy.provinceForLocalChannel("深圳都市频道"));
        assertEquals("深圳", ChannelNamePolicy.localCityForChannel("深圳都市频道"));
    }
}
