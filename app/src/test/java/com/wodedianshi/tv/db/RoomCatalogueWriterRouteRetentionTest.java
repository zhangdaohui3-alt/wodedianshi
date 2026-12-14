package com.wodedianshi.tv.db;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class RoomCatalogueWriterRouteRetentionTest {
    private static BackupSourceEntity source(String url,int priority) {
        return new BackupSourceEntity("c1",url,priority,"[]");
    }
    private static RoomCatalogueWriter.PreparedChannel prepared(List<String> urls) {
        ChannelEntity channel=new ChannelEntity("c1","央视九套|new-0","央视九套",
            urls.get(0),"央视","央视","cctv-9","央视九套","[]",0,0);
        ArrayList<BackupSourceEntity> rows=new ArrayList<>();
        for(int i=0;i<urls.size();i++)rows.add(source(urls.get(i),i));
        return new RoomCatalogueWriter.PreparedChannel(channel,rows);
    }

    @Test public void oneDiscoveredRouteDoesNotEraseSevenPriorRoutes() {
        ArrayList<String> priorUrls=new ArrayList<>();
        HashMap<String,BackupSourceEntity> prior=new HashMap<>();
        for(int i=0;i<8;i++){
            String url="https://old"+i+".example/live";
            priorUrls.add(url);prior.put(url,source(url,i));
        }
        RoomCatalogueWriter.PreparedChannel next=prepared(
            Collections.singletonList("https://new.example/live"));
        RoomCatalogueWriter.retainPriorRoutesForUnderfilledSnapshot(next,prior);
        assertEquals(8,next.sources.size());
        assertEquals("https://new.example/live",next.sources.get(0).url);
        for(int i=0;i<7;i++)assertEquals(priorUrls.get(i),next.sources.get(i+1).url);
    }

    @Test public void fullEightRouteResultRemainsAuthoritative() {
        ArrayList<String> urls=new ArrayList<>();
        for(int i=0;i<8;i++)urls.add("https://new"+i+".example/live");
        HashMap<String,BackupSourceEntity> prior=new HashMap<>();
        prior.put("https://old.example/live",source("https://old.example/live",0));
        RoomCatalogueWriter.PreparedChannel next=prepared(urls);
        RoomCatalogueWriter.retainPriorRoutesForUnderfilledSnapshot(next,prior);
        assertEquals(8,next.sources.size());
        assertFalse(next.sources.stream().anyMatch(s->s.url.contains("old.example")));
    }

    @Test public void retainedRoutesAreDeduplicatedAndPrioritiesStayContiguous() {
        String shared="https://shared.example/live";
        HashMap<String,BackupSourceEntity> prior=new HashMap<>();
        prior.put(shared,source(shared,0));
        prior.put("https://old.example/live",source("https://old.example/live",1));
        RoomCatalogueWriter.PreparedChannel next=prepared(Arrays.asList(shared,"https://new.example/live"));
        RoomCatalogueWriter.retainPriorRoutesForUnderfilledSnapshot(next,prior);
        assertEquals(3,next.sources.size());
        for(int i=0;i<next.sources.size();i++)assertEquals(i,next.sources.get(i).priority);
    }
}
