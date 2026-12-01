package com.wodedianshi.tv;

import static org.junit.Assert.*;
import org.junit.Test;

public class VodPlaybackQualityMonitorTest {
    @Test public void measuredUhdFormatIsRecognizedAndAverageBitrateWins() {
        VodVideoQualityPolicy.Profile profile=VodPlaybackQualityMonitor.fromMeasuredFormat(
                3840,2160,6,"hvc1.2.4.L153",59.94f,18000000L,24000000L);
        assertEquals(VodVideoQualityPolicy.Resolution.UHD_4K,profile.resolution);
        assertEquals(VodVideoQualityPolicy.DynamicRange.HDR10,profile.dynamicRange);
        assertEquals(VodVideoQualityPolicy.Codec.HEVC,profile.codec);
        assertEquals(18000000L,profile.bitrate);
        assertTrue(profile.isVerified4k());
        assertTrue(VodPlaybackQualityMonitor.describe(profile).contains("HDR10"));
    }

    @Test public void hlgAndSdrTransfersAreNotConfused() {
        VodVideoQualityPolicy.Profile hlg=VodPlaybackQualityMonitor.fromMeasuredFormat(
                1920,1080,7,"avc1.640028",25f,0L,6000000L);
        VodVideoQualityPolicy.Profile sdr=VodPlaybackQualityMonitor.fromMeasuredFormat(
                1920,1080,3,"avc1.640028",25f,0L,6000000L);
        assertEquals(VodVideoQualityPolicy.DynamicRange.HLG,hlg.dynamicRange);
        assertEquals(VodVideoQualityPolicy.DynamicRange.SDR,sdr.dynamicRange);
        assertEquals(6000000L,hlg.bitrate);
    }

    @Test public void missingDimensionsNeverClaimFourK() {
        VodVideoQualityPolicy.Profile profile=VodPlaybackQualityMonitor.fromMeasuredFormat(
                0,0,0,"",0f,0L,0L);
        assertEquals(VodVideoQualityPolicy.Resolution.UNKNOWN,profile.resolution);
        assertFalse(profile.isVerified4k());
    }
}
