package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodVideoQualityPolicyTest {
    @Test public void classifiesMeasuredResolutionIncludingPortraitStreams() {
        assertEquals(VodVideoQualityPolicy.Resolution.UHD_4K,
                VodVideoQualityPolicy.classifyResolution(3840, 2160));
        assertEquals(VodVideoQualityPolicy.Resolution.UHD_4K,
                VodVideoQualityPolicy.classifyResolution(2160, 3840));
        assertEquals(VodVideoQualityPolicy.Resolution.UHD_4K,
                VodVideoQualityPolicy.classifyResolution(3840, 1600));
        assertEquals(VodVideoQualityPolicy.Resolution.FULL_HD,
                VodVideoQualityPolicy.classifyResolution(1920, 1080));
        assertEquals(VodVideoQualityPolicy.Resolution.HD,
                VodVideoQualityPolicy.classifyResolution(1280, 720));
        assertEquals(VodVideoQualityPolicy.Resolution.UNKNOWN,
                VodVideoQualityPolicy.classifyResolution(0, 0));
    }

    @Test public void parsesHdrAndCodecFromMeasuredMetadata() {
        VodVideoQualityPolicy.Profile profile =
                VodVideoQualityPolicy.fromMeasuredMetadata(3840, 2160,
                        "SMPTE ST 2084 PQ", "hvc1", 59.94f, 18000000L);
        assertEquals(VodVideoQualityPolicy.DynamicRange.HDR10, profile.dynamicRange);
        assertEquals(VodVideoQualityPolicy.Codec.HEVC, profile.codec);
        assertEquals(59940, profile.frameRateMilli);
        assertTrue(profile.isVerified4k());
        assertEquals("4K", profile.resolutionLabel());
    }

    @Test public void recognizesDolbyVisionAndAv1() {
        VodVideoQualityPolicy.Profile profile =
                VodVideoQualityPolicy.fromMeasuredMetadata(7680, 4320,
                        "Dolby Vision", "av01", Float.NaN, -1);
        assertEquals(VodVideoQualityPolicy.Resolution.UHD_8K, profile.resolution);
        assertEquals(VodVideoQualityPolicy.DynamicRange.DOLBY_VISION, profile.dynamicRange);
        assertEquals(VodVideoQualityPolicy.Codec.AV1, profile.codec);
        assertEquals(0, profile.frameRateMilli);
        assertEquals(0L, profile.bitrate);
    }

    @Test public void catalogueLabelAloneCannotVerify4k() {
        VodVideoQualityPolicy.Profile profile =
                VodVideoQualityPolicy.fromMeasuredMetadata(0, 0, "4K HDR", "HEVC", 0, 0);
        assertFalse(profile.isVerified4k());
        assertEquals(VodVideoQualityPolicy.Resolution.UNKNOWN, profile.resolution);
    }
}
