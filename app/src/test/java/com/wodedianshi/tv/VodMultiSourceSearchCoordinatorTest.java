package com.wodedianshi.tv;

import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class VodMultiSourceSearchCoordinatorTest {
    private VodSourceDefinitionParser.Source source(String key,String name,String endpoint) {
        return VodSourceDefinitionParser.parseTvBoxConfig("{\"sites\":[{\"key\":\""+key
                +"\",\"name\":\""+name+"\",\"api\":\""+endpoint+"\"}]}").sources.get(0);
    }

    private TvBoxCmsApiAdapter.VodItem item(String id,String name,String year,String category) {
        String json="{\"list\":[{\"vod_id\":\""+id+"\",\"vod_name\":\""+name
                +"\",\"vod_year\":\""+year+"\",\"type_name\":\""+category+"\"}]}";
        return TvBoxCmsApiAdapter.parseResponse(json).get(0);
    }

    @Test public void mergesSameFilmFromDifferentSourcesAndPreservesBothLines() {
        VodSourceDefinitionParser.Source a=source("a","站点A","https://a.example/api");
        VodSourceDefinitionParser.Source b=source("b","站点B","https://b.example/api");
        VodMultiSourceSearchCoordinator.SearchResult result=VodMultiSourceSearchCoordinator.search(
                Arrays.asList(a,b),"霸王别姬",1,20,2000,(s,q,p,z)->Collections.singletonList(
                        item(s==a?"1":"88","霸王别姬","1993","电影")));
        assertEquals(1,result.movies.size());
        assertEquals(2,result.movies.get(0).sources.size());
        assertEquals(2,result.searchedSources);
    }

    @Test public void differentYearsAndUnknownCategoriesAreNotFuzzyMerged() {
        VodSourceDefinitionParser.Source a=source("a","A","https://a.example/api");
        VodSourceDefinitionParser.Source b=source("b","B","https://b.example/api");
        VodMultiSourceSearchCoordinator.SearchResult result=VodMultiSourceSearchCoordinator.search(
                Arrays.asList(a,b),"Dune",1,20,2000,(s,q,p,z)->Collections.singletonList(
                        item("1","Dune",s==a?"1984":"2021",s==a?"电影":"电影")));
        assertEquals(2,result.movies.size());
        VodMultiSourceSearchCoordinator.SearchResult unknown=VodMultiSourceSearchCoordinator.search(
                Arrays.asList(a,b),"同名",1,20,2000,(s,q,p,z)->Collections.singletonList(
                        item("1","同名","2020","")));
        assertEquals(2,unknown.movies.size());
    }

    @Test public void oneSourceFailureDoesNotBlockAnother() {
        VodSourceDefinitionParser.Source a=source("a","故障源","https://a.example/api");
        VodSourceDefinitionParser.Source b=source("b","正常源","https://b.example/api");
        VodMultiSourceSearchCoordinator.SearchResult result=VodMultiSourceSearchCoordinator.search(
                Arrays.asList(a,b),"电影",1,20,2000,(s,q,p,z)->{
                    if(s==a) throw new java.io.IOException("模拟超时");
                    return Collections.singletonList(item("2","电影B","2022","电影"));
                });
        assertEquals(1,result.movies.size());
        assertEquals(1,result.failures.size());
        assertEquals("故障源",result.failures.get(0).sourceName);
    }

    @Test public void skipsM3uAndNonSearchableSources() {
        VodSourceDefinitionParser.Source a=source("a","CMS","https://a.example/api");
        VodSourceDefinitionParser.Source m3u=VodSourceDefinitionParser.parseM3uUrl(
                "https://m.example/list.m3u","M3U").sources.get(0);
        VodMultiSourceSearchCoordinator.SearchResult result=VodMultiSourceSearchCoordinator.search(
                Arrays.asList(a,m3u),"film",1,20,2000,(s,q,p,z)->Collections.singletonList(
                        item("1","Film","2020","电影")));
        assertEquals(1,result.searchedSources);
    }

    @Test public void duplicateSourceEntriesAreOnlyQueriedOnce() {
        VodSourceDefinitionParser.Source a=source("a","A","https://a.example/api");
        final java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        VodMultiSourceSearchCoordinator.SearchResult result=VodMultiSourceSearchCoordinator.search(
                Arrays.asList(a,a),"film",1,20,2000,(s,q,p,z)->{
                    calls.incrementAndGet();
                    return Collections.singletonList(item("1","Film","2020","电影"));
                });
        assertEquals(1,calls.get());
        assertEquals(1,result.searchedSources);
    }

    @Test public void lateResultAfterCoordinatorTimeoutCannotClearCircuitBreaker() throws Exception {
        final java.util.concurrent.atomic.AtomicLong now=
                new java.util.concurrent.atomic.AtomicLong(1000L);
        VodSourceHealthTracker health=new VodSourceHealthTracker(1,100L,1000L,now::get);
        VodSourceDefinitionParser.Source a=source("late","慢响应源","https://late.example/api");
        final java.util.concurrent.atomic.AtomicBoolean returnedLate=
                new java.util.concurrent.atomic.AtomicBoolean(false);
        VodMultiSourceSearchCoordinator.SearchResult result=
                VodMultiSourceSearchCoordinator.search(Collections.singletonList(a),"电影",1,20,400,
                        (src,q,p,z)->{
                            long end=System.nanoTime()+java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(700L);
                            while(System.nanoTime()<end) {
                                try {
                                    java.util.concurrent.TimeUnit.NANOSECONDS.sleep(end-System.nanoTime());
                                } catch(InterruptedException ignored) {
                                    // Simulate a transport that finishes despite cancellation.
                                }
                            }
                            returnedLate.set(true);
                            return Collections.singletonList(item("1","迟到结果","2024","电影"));
                        },health);
        assertEquals(1,result.timedOutSources);
        Thread.sleep(400L);
        assertTrue("the simulated transport should finish after timeout",returnedLate.get());
        VodSourceHealthTracker.Snapshot snapshot=health.snapshot(a.id);
        assertEquals(1,snapshot.failureCount);
        assertEquals(1,snapshot.consecutiveFailures);
        assertFalse(snapshot.probeSucceeded);
        assertEquals(VodSourceHealthTracker.Availability.OPEN,snapshot.availability);
    }

    @Test public void rejectsEmptyQuery() {
        try {
            VodMultiSourceSearchCoordinator.search(Collections.emptyList()," ",1,20,1000,
                    (s,q,p,z)->Collections.emptyList());
            fail();
        } catch(IllegalArgumentException expected) {}
    }

    @Test public void mergesDuplicateRecordsFromSameSourceWithoutDroppingPlayLines() {
        VodSourceDefinitionParser.Source a=source("a","站点A","https://a.example/api");
        TvBoxCmsApiAdapter.VodItem first=TvBoxCmsApiAdapter.parseResponse(
                "{\"list\":[{\"vod_id\":\"1\",\"vod_name\":\"测试电影\",\"vod_year\":\"2024\","
                +"\"type_name\":\"动作片\",\"vod_play_from\":\"线路一\","
                +"\"vod_play_url\":\"正片$https://a.example/1.m3u8\"}]}").get(0);
        TvBoxCmsApiAdapter.VodItem second=TvBoxCmsApiAdapter.parseResponse(
                "{\"list\":[{\"vod_id\":\"2\",\"vod_name\":\"测试电影\",\"vod_year\":\"2024\","
                +"\"type_name\":\"动作片\",\"vod_play_from\":\"线路二\","
                +"\"vod_play_url\":\"正片$https://a.example/2.m3u8\"}]}").get(0);
        VodMultiSourceSearchCoordinator.SearchResult result=VodMultiSourceSearchCoordinator.search(
                Collections.singletonList(a),"测试电影",1,20,2000,
                (s,q,p,z)->Arrays.asList(first,second));
        assertEquals(1,result.movies.size());
        assertEquals(2,result.movies.get(0).sources.size());
        assertEquals("1",result.movies.get(0).sources.get(0).item.id);
        assertEquals("2",result.movies.get(0).sources.get(1).item.id);
        assertEquals(1,result.movies.get(0).sources.get(0).item.playLines.size());
        assertEquals(1,result.movies.get(0).sources.get(1).item.playLines.size());
        assertEquals(VodCatalogIdentityPolicy.MediaType.MOVIE,result.movies.get(0).mediaType);
    }

    @Test public void duplicateRowsWithSameProviderItemIdMergeTheirPlayLines() {
        VodSourceDefinitionParser.Source a=source("a","站点A","https://a.example/api");
        TvBoxCmsApiAdapter.VodItem first=TvBoxCmsApiAdapter.parseResponse(
                "{\\"list\\":[{\\"vod_id\\":\\"same\\",\\"vod_name\\":\\"测试电影\\",\\"vod_year\\":\\"2024\\","
                +"\\"type_name\\":\\"动作片\\",\\"vod_play_from\\":\\"线路一\\","
                +"\\"vod_play_url\\":\\"正片$https://a.example/1.m3u8\\"}]}").get(0);
        TvBoxCmsApiAdapter.VodItem second=TvBoxCmsApiAdapter.parseResponse(
                "{\\"list\\":[{\\"vod_id\\":\\"same\\",\\"vod_name\\":\\"测试电影\\",\\"vod_year\\":\\"2024\\","
                +"\\"type_name\\":\\"动作片\\",\\"vod_play_from\\":\\"线路二\\","
                +"\\"vod_play_url\\":\\"正片$https://a.example/2.m3u8\\"}]}").get(0);
        VodMultiSourceSearchCoordinator.SearchResult result=VodMultiSourceSearchCoordinator.search(
                Collections.singletonList(a),"测试电影",1,20,2000,
                (s,q,p,z)->Arrays.asList(first,second));
        assertEquals(1,result.movies.size());
        assertEquals(1,result.movies.get(0).sources.size());
        assertEquals("same",result.movies.get(0).sources.get(0).item.id);
        assertEquals(2,result.movies.get(0).sources.get(0).item.playLines.size());
    }

    @Test public void coordinatorUsesSourceHealthCooldownAndDoesNotClaimPlaybackVerified() {
        final java.util.concurrent.atomic.AtomicLong now=
                new java.util.concurrent.atomic.AtomicLong(1000L);
        VodSourceHealthTracker health=new VodSourceHealthTracker(1,100L,1000L,now::get);
        VodSourceDefinitionParser.Source a=source("health","健康检测源","https://health.example/api");
        final java.util.concurrent.atomic.AtomicInteger calls=
                new java.util.concurrent.atomic.AtomicInteger();
        VodMultiSourceSearchCoordinator.SearchResult failed=
                VodMultiSourceSearchCoordinator.search(Collections.singletonList(a),"电影",1,20,1000,
                        (s,q,p,z)->{
                            calls.incrementAndGet();
                            throw new java.net.SocketTimeoutException("timeout");
                        },health);
        assertEquals(1,failed.failures.size());
        assertFalse(health.tryAcquire(a.id));
        VodMultiSourceSearchCoordinator.SearchResult skipped=
                VodMultiSourceSearchCoordinator.search(Collections.singletonList(a),"电影",1,20,1000,
                        (s,q,p,z)->{
                            calls.incrementAndGet();
                            return Collections.singletonList(item("1","电影","2024","电影"));
                        },health);
        assertEquals(0,skipped.searchedSources);
        assertEquals(1,skipped.failures.size());
        assertEquals("来源处于冷却或停用状态",skipped.failures.get(0).reason);
        assertEquals(1,calls.get());
        now.addAndGet(100L);
        VodMultiSourceSearchCoordinator.SearchResult recovered=
                VodMultiSourceSearchCoordinator.search(Collections.singletonList(a),"电影",1,20,1000,
                        (s,q,p,z)->Collections.singletonList(item("1","电影","2024","电影")),health);
        assertEquals(1,recovered.searchedSources);
        assertFalse(health.snapshot(a.id).playbackVerified);
    }
}