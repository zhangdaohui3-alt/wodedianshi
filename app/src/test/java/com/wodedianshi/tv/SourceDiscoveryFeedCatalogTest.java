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
        assertEquals(11,china);
        assertEquals(14,hmt);
        for(int i=0;i<china;i++){
            assertFalse("Foreign country feed inside mainland stage: "+feeds[i],
                feeds[i].contains("/countries/us.m3u"));
            assertFalse("Global world index inside mainland stage: "+feeds[i],
                feeds[i].contains("/iptv/index.m3u"));
        }
        assertTrue(feeds[china].contains("/countries/hk.m3u"));
        assertTrue(feeds[china+1].contains("/countries/mo.m3u"));
        assertTrue(feeds[china+2].contains("/countries/tw.m3u"));
        assertTrue(feeds[hmt].contains("/countries/us.m3u"));
    }

    @Test public void builtInFeedIdentityIsExplicitStableAndUnique() {
        String[] feeds=SourceDiscoveryFeedCatalog.feeds();
        HashSet<String> ids=new HashSet<>();
        for(int i=0;i<feeds.length;i++) {
            String id=SourceDiscoveryFeedCatalog.sourceId(i);
            assertNotNull(id);
            assertFalse("Missing stable feed identity at "+i,id.trim().isEmpty());
            assertTrue("Duplicate stable feed identity: "+id,ids.add(id));
        }
        assertEquals("",SourceDiscoveryFeedCatalog.sourceId(-1));
        assertEquals("",SourceDiscoveryFeedCatalog.sourceId(feeds.length));
        assertEquals("builtin.cn.cctv",SourceDiscoveryFeedCatalog.sourceId(0));
        assertEquals("builtin.cn.cctv",SourceDiscoveryFeedCatalog.sourceId(feeds[0]));
        assertEquals("",SourceDiscoveryFeedCatalog.sourceId("https://unknown.invalid/playlist.m3u"));
        assertEquals("builtin.global.iptv-org-index",SourceDiscoveryFeedCatalog.sourceId(feeds.length-1));
    }

    @Test public void directoryCatalogIsStableUniqueAndCallerCannotMutateIt() {
        String[] first=SourceDiscoveryFeedCatalog.feeds();
        assertTrue(first.length>=20);
        assertEquals(first.length,new HashSet<>(Arrays.asList(first)).size());
        String expected=first[0];
        first[0]="malicious-change";
        assertEquals(expected,SourceDiscoveryFeedCatalog.feeds()[0]);
    }

    private static int indexOf(String[] feeds,String match) {
        for(int i=0;i<feeds.length;i++)if(feeds[i].contains(match))return i;
        return -1;
    }
}
