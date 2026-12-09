package com.wodedianshi.domain.channel;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class HdChannelPolicyTest {
    @Test public void recognizesChineseAndExplicitResolutionMetadata() {
        assertTrue(HdChannelPolicy.isHd("CCTV-1高清", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("Hunan TV 1080p", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("Dragon TV UHD", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("Channel HD", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("CCTV-4K", "", "", "", "", null));
        assertTrue(HdChannelPolicy.isHd("CCTV-1", "中国-综合", "", "CCTV1.cn@HD", "", null));
    }

    @Test public void recognizesResolutionQualifiedBackupRouteEvenWhenPrimaryIsSd() {
        assertTrue(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/sd/index.m3u8",
                Arrays.asList("https://x/1080p/index.m3u8")));
        assertTrue(HdChannelPolicy.isHd("Local TV", "", "", "", "",
                Arrays.asList("https://x/stream?profile=1080p")));
    }

    @Test public void rejectsAmbiguousHdRouteLabelsAndSdOnlyRoutes() {
        assertFalse(HdChannelPolicy.isHd("HDMI News", "", "", "", "", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "综合频道", "", "", "https://x/stream/hdmi/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/stream/hd/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "", "", "", "https://x/480p/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd(null, null, null, null, null, null));
    }

    @Test public void recognizesActualUhdResolutionInRouteMetadata() {
        assertTrue(HdChannelPolicy.isHd("苏州4K", "中国-地方", "", "Suzhou4K.cn@UHD",
                "https://stream.example/live/2160p/index.m3u8", null));
        assertTrue(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live/2160p/index.m3u8", null));
        assertTrue(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live?size=3840x2160", null));
        assertTrue(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live/4320p/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("地方综合", "", "", "", "https://cdn.example/live/720x576/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("CCTV-1", "中国-综合", "", "CCTV1.cn@SD",
                "https://stream.example/live/576p/index.m3u8", null));
    }

    @Test public void bitrateAloneDoesNotProveHdResolution() {
        assertFalse(HdChannelPolicy.isHd("Local TV", "", "", "", "https://x/live?quality=4000kbps", null));
        assertFalse(HdChannelPolicy.isHd("Local TV", "", "", "", "https://x/master_8000/index.m3u8", null));
        assertFalse(HdChannelPolicy.isHd("Local TV", "", "", "", "",
                Arrays.asList("https://x/master_5000/index.m3u8")));
    }
}
