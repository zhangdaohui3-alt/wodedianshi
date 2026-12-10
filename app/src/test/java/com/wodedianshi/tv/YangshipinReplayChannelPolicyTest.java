package com.wodedianshi.tv;

import static org.junit.Assert.*;

import org.junit.Test;

public class YangshipinReplayChannelPolicyTest {
    @Test public void mapsCctvOneToExplicitYangshipinPidAndSid() {
        YangshipinReplayChannelPolicy.Identity identity =
                YangshipinReplayChannelPolicy.forChannelKey("cctv1");
        assertNotNull(identity);
        assertEquals("600001859", identity.pid);
        assertEquals("2024078201", identity.sid);
        assertEquals("fhd", identity.stream);
    }

    @Test public void normalizesCctvAliasesWithoutFuzzyNameMatching() {
        assertEquals("600001817",
                YangshipinReplayChannelPolicy.forChannelKey("CCTV-5+").pid);
        assertEquals("600099502",
                YangshipinReplayChannelPolicy.forChannelKey("cctv16-4k").pid);
        assertNull(YangshipinReplayChannelPolicy.forChannelKey("CCTV-1 综合高清"));
        assertNull(YangshipinReplayChannelPolicy.forChannelKey("unknown"));
    }

    @Test public void exposesOnlyExplicitlyMappedChannels() {
        assertEquals(21, YangshipinReplayChannelPolicy.mappedChannelCount());
    }
    @Test public void resolvesCctvDisplayLabelsWithoutConfusingCctvOneAndTen() {
        assertEquals("cctv1", YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV-1 综合高清", "").channelKey);
        assertEquals("cctv10", YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV-10", "cctv10.cn").channelKey);
        assertEquals("cctv5plus", YangshipinReplayChannelPolicy.forChannelLabel(
                "CCTV-5+ 体育赛事", "").channelKey);
        assertNull(YangshipinReplayChannelPolicy.forChannelLabel("CCTV-100 测试", ""));
    }

}
