package com.wodedianshi.tv;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class VodResolutionPolicyTest {
    @Test public void classifiesRealDimensionsWithoutTrustingUrlNames() {
        assertEquals(VodResolutionPolicy.Tier.UHD_8K, VodResolutionPolicy.classify(7680, 4320));
        assertEquals(VodResolutionPolicy.Tier.UHD_4K, VodResolutionPolicy.classify(3840, 2160));
        assertEquals(VodResolutionPolicy.Tier.QHD, VodResolutionPolicy.classify(2560, 1440));
        assertEquals(VodResolutionPolicy.Tier.FULL_HD, VodResolutionPolicy.classify(1920, 1080));
        assertEquals(VodResolutionPolicy.Tier.HD, VodResolutionPolicy.classify(1280, 720));
        assertEquals(VodResolutionPolicy.Tier.SD, VodResolutionPolicy.classify(854, 480));
        assertEquals(VodResolutionPolicy.Tier.UNKNOWN, VodResolutionPolicy.classify(0, 2160));
    }

    @Test public void filtersRequestedTierAndSortsItsVariantsByBandwidth() {
        HlsVariantPolicy.Variant hd = new HlsVariantPolicy.Variant("https://a/720.m3u8", 2_000_000, 1280, 720);
        HlsVariantPolicy.Variant fourKLow = new HlsVariantPolicy.Variant("https://a/4k-low.m3u8", 8_000_000, 3840, 2160);
        HlsVariantPolicy.Variant fullHd = new HlsVariantPolicy.Variant("https://a/1080.m3u8", 4_000_000, 1920, 1080);
        HlsVariantPolicy.Variant fourKHigh = new HlsVariantPolicy.Variant("https://a/4k-high.m3u8", 16_000_000, 3840, 2160);
        List<HlsVariantPolicy.Variant> matches = VodResolutionPolicy.inTier(
                Arrays.asList(hd, fourKLow, fullHd, fourKHigh), VodResolutionPolicy.Tier.UHD_4K);
        assertEquals(2, matches.size());
        assertSame(fourKHigh, matches.get(0));
        assertSame(fourKLow, matches.get(1));
    }

    @Test public void ranksByActualDimensionsAndKeepsUnknownOnlyAsUnknownFallback() {
        HlsVariantPolicy.Variant unknown = new HlsVariantPolicy.Variant("https://a/2160p-name.m3u8", 30_000_000, 0, 0);
        HlsVariantPolicy.Variant hd = new HlsVariantPolicy.Variant("https://a/hd.m3u8", 3_000_000, 1280, 720);
        HlsVariantPolicy.Variant fourK = new HlsVariantPolicy.Variant("https://a/stream.m3u8", 12_000_000, 3840, 2160);
        List<HlsVariantPolicy.Variant> ranked = VodResolutionPolicy.rankAdvertised(
                Arrays.asList(unknown, hd, fourK));
        assertEquals(VodResolutionPolicy.Tier.UHD_4K, VodResolutionPolicy.classify(ranked.get(0)));
        assertEquals(VodResolutionPolicy.Tier.HD, VodResolutionPolicy.classify(ranked.get(1)));
        assertEquals(VodResolutionPolicy.Tier.UNKNOWN, VodResolutionPolicy.classify(ranked.get(2)));
        assertEquals("清晰度未知", VodResolutionPolicy.label(unknown));
    }

    @Test public void emptyOrUnknownRequestsNeverInventQualityOptions() {
        assertTrue(VodResolutionPolicy.inTier(null, VodResolutionPolicy.Tier.UHD_4K).isEmpty());
        assertTrue(VodResolutionPolicy.inTier(Collections.<HlsVariantPolicy.Variant>emptyList(),
                VodResolutionPolicy.Tier.UHD_4K).isEmpty());
        assertTrue(VodResolutionPolicy.inTier(
                Collections.singletonList(new HlsVariantPolicy.Variant("https://a/x", 1, 0, 0)),
                VodResolutionPolicy.Tier.UNKNOWN).isEmpty());
    }
}
