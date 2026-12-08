package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class HdChannelPolicyTest {
    @Test public void recognizesExplicitChineseAndResolutionLabels() {
        assertTrue(HdChannelPolicy.matches("CCTV-1高清", "", "", ""));
        assertTrue(HdChannelPolicy.matches("湖南卫视", "高清频道", "", ""));
        assertTrue(HdChannelPolicy.matches("CCTV5-1080P", "", "", ""));
        assertTrue(HdChannelPolicy.matches("CCTV-4K", "", "", ""));
        assertTrue(HdChannelPolicy.matches("News FHD", "", "", ""));
        assertTrue(HdChannelPolicy.matches("Station", "UHD", "", ""));
        assertTrue(HdChannelPolicy.matches("Station", "", "Station HD", ""));
        assertTrue(HdChannelPolicy.matches("Station", "", "", "station.720p"));
    }

    @Test public void rejectsAmbiguousNamesWithoutQualityEvidence() {
        assertFalse(HdChannelPolicy.matches("CCTV-1", "央视", "", ""));
        assertFalse(HdChannelPolicy.matches("HDMI测试频道", "", "", ""));
        assertFalse(HdChannelPolicy.matches("SHDTV", "", "", ""));
        assertFalse(HdChannelPolicy.matches("Discovery Channel", "", "", ""));
        assertFalse(HdChannelPolicy.matches(null, null, null, null));
    }
}
