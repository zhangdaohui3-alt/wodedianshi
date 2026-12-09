package com.wodedianshi.domain.channel;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class HdChannelPolicyTest {
    @Test public void recognizesExplicitChineseAndResolutionMetadata() {
        assertTrue(HdChannelPolicy.isHd("CCTV-1高清", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("Hunan TV 1080p", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("Dragon TV UHD", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("Channel HD", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("CCTV-4K", "", "", "", "", null));
    }

    @Test public void ignoresEpgIdentifierQualitySuffixes() {
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "中国-综合", "", "CCTV1.cn@HD", "", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "", "", "CCTV1_1080p", "", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "中国-综合", "", "CCTV1.cn@SD",
                "https://stream.example/live/576p/index.m3u8", null));
    }

    @Test public void acceptsExplicitHdBackupRouteButNotBitrateOnly() {
        assertTrue(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/sd/index.m3u8",
                Arrays.asList("https://x/master_5000/1080p/index.m3u8")));
        assertTrue(HdChannelPolicy.isHd("Local TV", "", "", "",
                "https://x/stream?profile=1080p", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/master_5000/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("Local TV", "", "", "",
                "https://x/live?quality=4000kbps", null));
    }

    @Test public void rejectsHostNamesGenericHdPathAndSdOnlyRoutes() {
        assertFalse(HdChannelPolicy.isHd("HDMI News", "", "", "", "", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "综合频道", "", "", "https://hd.example/live/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/stream/hdmi/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/hd/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/480p/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd(null, null, null, null, null, null));
    }

    @Test public void measuredHdRequiresAtLeast1280By720() {
        assertTrue(HdChannelPolicy.isMeasuredHd(1280,720));
        assertTrue(HdChannelPolicy.isMeasuredHd(1920,1080));
        assertTrue(HdChannelPolicy.isMeasuredHd(3840,2160));
        assertFalse(HdChannelPolicy.isMeasuredHd(854,480));
        assertFalse(HdChannelPolicy.isMeasuredHd(1024,576));
        assertFalse(HdChannelPolicy.isMeasuredHd(1920,540));
        assertFalse(HdChannelPolicy.isMeasuredHd(0,1080));
    }

    @Test public void recognizesExplicitResolutionInRouteMetadata() {
        assertTrue(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live/2160p/index.m3u8", null));
        assertTrue(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live?size=3840x2160", null));
        assertTrue(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live/4320p/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live/720x576/index.m3u8", null));
    }
}
