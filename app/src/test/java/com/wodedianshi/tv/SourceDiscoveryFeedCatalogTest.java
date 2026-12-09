package com.wodedianshi.tv;

import java.util.Arrays;
import java.util.HashSet;
import org.junit.Test;
import static org.junit.Assert.*;

public class SourceDiscoveryFeedCatalogTest {
    @Test public void localCountyCatalogIsBeforeGlobalAndCrossCountryIndexes() {
        String[] feeds=SourceDiscoveryFeedCatalog.feeds();
        int county=indexOf(feeds,"cs3306/IPTV-Sources");
        int cn=indexOf(feeds,"/streams/cn.m3u");
        int worldwide=indexOf(feeds,"/iptv/index.m3u");
        assertTrue(county>=0);
        assertTrue(cn>county);
        assertTrue(worldwide>cn);
        assertTrue(county<6);
    }

    @Test public void firstDiscoveryStageIsMainlandBeforeHmtAndInternational() {
        String[] feeds=SourceDiscoveryFeedCatalog.feeds();
        int china=SourceDiscoveryFeedCatalog.MAINLAND_FEED_COUNT;
        int hmt=SourceDiscoveryFeedCatalog.CHINESE_REGION_FEED_COUNT;
        assertEquals(15,china);
        assertEquals(18,hmt);
        for(int i=0;i<china;i++){
            assertFalse("Foreign country feed inside mainland stage: "+feeds[i],
                feeds[i].contains("/countries/us.m3u"));
            assertFalse("Global world index inside mainland stage: "+feeds[i],
                feeds[i].contains("/iptv/index.m3u"));
        }
        int local=indexOf(feeds,"cupid940322/iptv-playlist/main/china-local.m3u8");
        int autoRefresh=indexOf(feeds,"hujingguang/ChinaIPTV/main/cnTV_AutoUpdate.m3u8");
        int verified=indexOf(feeds,"zyq1120/iptv-playlist/main/iptv-ffprobe-only.m3u");
        int fourK=indexOf(feeds,"zyq1120/iptv-4k/main/4k.m3u");
        int hk=indexOf(feeds,"/countries/hk.m3u");
        assertTrue(local>=0&&local<china);
        assertEquals(10,local);
        assertEquals(local+1,autoRefresh);
        assertEquals(autoRefresh+1,verified);
        assertEquals(verified+1,fourK);
        assertEquals(fourK+1,SourceDiscoveryFeedCatalog.MIGU_LIVE_FEED_INDEX);
        assertEquals(china-1,SourceDiscoveryFeedCatalog.MIGU_LIVE_FEED_INDEX);
        assertEquals(china,hk);
        assertTrue(feeds[hk+1].contains("/countries/mo.m3u"));
        assertTrue(feeds[hk+2].contains("/countries/tw.m3u"));
        assertTrue(SourceDiscoveryFeedCatalog.isMiguLiveFeed(SourceDiscoveryFeedCatalog.MIGU_LIVE_FEED_INDEX));
        assertFalse(SourceDiscoveryFeedCatalog.isMiguLiveFeed(hk));
        assertTrue(feeds[SourceDiscoveryFeedCatalog.MIGU_LIVE_FEED_INDEX]
                .contains("/CCSH/IPTV/refs/heads/main/live_lite.m3u"));
        assertFalse(Arrays.toString(feeds).contains("wujiangliu/live-sources"));
        assertFalse(Arrays.toString(feeds).contains("migu_video/interface.txt"));
        assertTrue(feeds[hmt].contains("/countries/us.m3u"));
        assertEquals("china",SourceFeedScopePolicy.scopeForFeed(
                feeds[SourceDiscoveryFeedCatalog.MIGU_LIVE_FEED_INDEX]));
    }

    @Test public void directoryCatalogIsStableUniqueAndCallerCannotMutateIt() {
        String[] first=SourceDiscoveryFeedCatalog.feeds();
        assertTrue(first.length>=20);
        assertEquals(first.length,new HashSet<>(Arrays.asList(first)).size());
        String expected=first[0];
        first[0]="malicious-change";
        assertEquals(expected,SourceDiscoveryFeedCatalog.feeds()[0]);
    }

    @Test public void feedIdentityIsStableAndDifferentFeedsDoNotShareReplayOwnership() {
        String[] feeds=SourceDiscoveryFeedCatalog.feeds();
        String first=SourceDiscoveryFeedCatalog.sourceId(feeds[0]);
        String second=SourceDiscoveryFeedCatalog.sourceId(feeds[1]);
        assertTrue(first.startsWith("m3u-"));
        assertEquals(first,SourceDiscoveryFeedCatalog.sourceId(feeds[0]));
        assertNotEquals(first,second);
        assertEquals("",SourceDiscoveryFeedCatalog.sourceId(" "));
    }

    private static int indexOf(String[] feeds,String match) {
        for(int i=0;i<feeds.length;i++)if(feeds[i].contains(match))return i;
        return -1;
    }
}
