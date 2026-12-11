package com.wodedianshi.tv;

import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayProgrammeCatalogTest {
    private static final long NOW=1700004000000L;
    private static final String CHANNEL="room-channel";
    private static EpgProgrammeEntity row(String feed,String channel,String provider,
            long start,long end,String title){
        return new EpgProgrammeEntity(feed,channel,provider,start,end,title,"desc",NOW);
    }
    private static ReplayProgrammeCatalog.SourceRoute route(String url,String scope,
            String owner,String tvgId){
        RoomCatalogueWriter.SourceReplayMetadata metadata=
                new RoomCatalogueWriter.SourceReplayMetadata("shift","","7",owner,tvgId,"");
        return new ReplayProgrammeCatalog.SourceRoute(url,
                new HashSet<>(Collections.singleton(scope)),metadata);
    }

    @Test public void mergesDuplicateFeedRowsAndKeepsDistinctPlayableRoutes(){
        EpgProgrammeEntity first=row("feed-a",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        EpgProgrammeEntity duplicate=row("feed-b",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Arrays.asList(first,duplicate),Arrays.asList(
                        route("https://live.example/a.m3u8","china","source-a","cctv1.cn"),
                        route("https://live.example/b.m3u8","china","source-b","cctv1.cn")),NOW);
        assertEquals(1,result.size());
        assertEquals("新闻联播",result.get(0).title);
        assertEquals(2,result.get(0).routes.size());
    }

    @Test public void programmeCatchupIdSurvivesRoomRowsIntoResolvedTemplate(){
        EpgProgrammeEntity programme=new EpgProgrammeEntity("feed",CHANNEL,"cctv1.cn",
                "provider-episode-42",1700000000000L,1700003600000L,"新闻联播","desc",NOW);
        RoomCatalogueWriter.SourceReplayMetadata metadata=new RoomCatalogueWriter.SourceReplayMetadata(
                "default","https://archive.example/{catchup-id}.m3u8","7","source","cctv1.cn","");
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),
                Collections.singletonList(new ReplayProgrammeCatalog.SourceRoute(
                        "https://live.example/a",Collections.singleton("china"),metadata)),NOW);
        assertEquals(1,result.size());
        assertEquals("https://archive.example/provider-episode-42.m3u8",
                result.get(0).routes.get(0).endpoint);
    }

    @Test public void duplicateFeedsKeepOneExplicitCatchupIdWhenOtherFeedOmitsIt(){
        EpgProgrammeEntity withoutId=row("feed-a",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        EpgProgrammeEntity withId=new EpgProgrammeEntity("feed-b",CHANNEL,"cctv1.cn",
                "episode-42",1700000000000L,1700003600000L,"新闻联播","desc",NOW);
        RoomCatalogueWriter.SourceReplayMetadata metadata=new RoomCatalogueWriter.SourceReplayMetadata(
                "default","https://archive.example/{catchup-id}.m3u8","7","source","cctv1.cn","");
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Arrays.asList(withoutId,withId),Collections.singletonList(
                        new ReplayProgrammeCatalog.SourceRoute("https://live.example/a",
                                Collections.singleton("china"),metadata)),NOW);
        assertEquals(1,result.size());
        assertEquals("episode-42",result.get(0).catchupId);
        assertEquals("https://archive.example/episode-42.m3u8",result.get(0).routes.get(0).endpoint);
    }

    @Test public void conflictingProviderCatchupIdsAreNotArbitrarilySelected(){
        EpgProgrammeEntity first=new EpgProgrammeEntity("feed-a",CHANNEL,"cctv1.cn",
                "episode-42",1700000000000L,1700003600000L,"新闻联播","desc",NOW);
        EpgProgrammeEntity second=new EpgProgrammeEntity("feed-b",CHANNEL,"cctv1.cn",
                "episode-43",1700000000000L,1700003600000L,"新闻联播","desc",NOW);
        RoomCatalogueWriter.SourceReplayMetadata metadata=new RoomCatalogueWriter.SourceReplayMetadata(
                "default","https://archive.example/{catchup-id}.m3u8","7","source","cctv1.cn","");
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(CHANNEL,
                Arrays.asList(first,second),Collections.singletonList(
                        new ReplayProgrammeCatalog.SourceRoute("https://live.example/a",
                                Collections.singleton("china"),metadata)),NOW);
        assertEquals(1,result.size());
        assertTrue(result.get(0).routes.isEmpty());
    }

    @Test public void excludesGlobalAndWrongProviderRoutes(){
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),Arrays.asList(
                        route("https://live.example/global.m3u8","global","global","cctv1.cn"),
                        route("https://live.example/wrong.m3u8","china","china-source","cctv2.cn")),NOW);
        assertEquals(1,result.size());
        assertTrue(result.get(0).routes.isEmpty());
    }

    @Test public void excludesRowsForDifferentCanonicalRoomChannel(){
        EpgProgrammeEntity wrong=row("feed","another-channel","cctv1.cn",
                1700000000000L,1700003600000L,"新闻联播");
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(wrong),
                Collections.singletonList(route("https://live.example/a.m3u8","china","source","cctv1.cn")),NOW);
        assertTrue(result.isEmpty());
    }

    @Test public void doesNotExposeProgrammeWithoutAnyResolvedCatchupRoute(){
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        ReplayProgrammeCatalog.SourceRoute missing=new ReplayProgrammeCatalog.SourceRoute(
                "https://live.example/a.m3u8",Collections.singleton("china"),null);
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(CHANNEL,
                Collections.singletonList(programme),Collections.singletonList(missing),NOW);
        assertEquals(1,result.size());
        assertTrue(result.get(0).routes.isEmpty());
    }

    @Test public void retainsEpgProgrammeWhenNoSourceRoutesExist(){
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),Collections.emptyList(),NOW);
        assertEquals(1,result.size());
        assertTrue(result.get(0).routes.isEmpty());
    }

    @Test public void guideRowsWithoutRoutesAreNotReportedAsPlayable() {
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        List<ReplayProgrammeCatalog.Programme> guideOnly=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),Collections.emptyList(),NOW);
        assertEquals(1,guideOnly.size());
        assertFalse(ReplayProgrammeCatalog.hasAnyPlayableRoute(guideOnly));
    }

    @Test public void oneConcreteRouteMakesProgrammeWindowReplayCapable() {
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        List<ReplayProgrammeCatalog.Programme> withRoute=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),
                Collections.singletonList(route("https://live.example/a.m3u8",
                        "china","source","cctv1.cn")),NOW);
        assertTrue(ReplayProgrammeCatalog.hasAnyPlayableRoute(withRoute));
    }

    @Test public void rejectsMalformedProgrammeWindow(){
        EpgProgrammeEntity malformed=row("feed",CHANNEL,"cctv1.cn",1700003600000L,
                1700000000000L,"新闻联播");
        assertTrue(ReplayProgrammeCatalog.resolveRows(CHANNEL,
                Collections.singletonList(malformed),
                Collections.singletonList(route("https://live.example/a.m3u8","china","source","cctv1.cn")),NOW).isEmpty());
    }
    @Test public void ordersReplayRoutesByExistingCataloguePriorityAndBoundsPool(){
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        ReplayProgrammeCatalog.SourceRoute lowRank=rankedRoute(
                "https://live.example/low.m3u8","source-low",20);
        ReplayProgrammeCatalog.SourceRoute bestRank=rankedRoute(
                "https://live.example/best.m3u8","source-best",2);
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),
                Arrays.asList(lowRank,bestRank),NOW);
        assertEquals(2,result.get(0).routes.size());
        // shift mode expands into the standard UTC query; assert route order
        // independently from its required programme-time parameters.
        assertTrue(result.get(0).routes.get(0).endpoint.startsWith(
                "https://live.example/best.m3u8?utc="));
        assertTrue(result.get(0).routes.get(1).endpoint.startsWith(
                "https://live.example/low.m3u8?utc="));
    }


    @Test public void sameEndpointRetainsIndependentPlaylistOwnersButDeduplicatesSameOwner(){
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        ReplayProgrammeCatalog.SourceRoute ownerA=rankedRoute(
                "https://live.example/shared.m3u8","source-a",2);
        ReplayProgrammeCatalog.SourceRoute ownerB=rankedRoute(
                "https://live.example/shared.m3u8","source-b",3);
        ReplayProgrammeCatalog.SourceRoute duplicateOwnerA=rankedRoute(
                "https://live.example/shared.m3u8","source-a",4);
        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),
                Arrays.asList(ownerA,ownerB,duplicateOwnerA),NOW);
        assertEquals(1,result.size());
        assertEquals(2,result.get(0).routes.size());
        assertEquals("source-a",result.get(0).routes.get(0).request.providerId);
        assertEquals("source-b",result.get(0).routes.get(1).request.providerId);
        assertEquals(result.get(0).routes.get(0).endpoint,result.get(0).routes.get(1).endpoint);
    }

    @Test public void preservesIndependentYangshipinRouteBeyondFortyLiveBackups(){
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        java.util.ArrayList<ReplayProgrammeCatalog.SourceRoute> routes=
                new java.util.ArrayList<>();
        for(int i=0;i<45;i++){
            routes.add(rankedRoute("https://live.example/backup-"+i+".m3u8",
                    "source-"+i,i));
        }
        RoomCatalogueWriter.SourceReplayMetadata yangshipin=
                new RoomCatalogueWriter.SourceReplayMetadata("yangshipin","","7","",
                        "yangshipin:cctv1","cctv1.cn","CCTV-1");
        routes.add(new ReplayProgrammeCatalog.SourceRoute(
                "https://www.yangshipin.cn/",Collections.singleton("china"),
                yangshipin,90000));

        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),routes,NOW);

        assertEquals(1,result.size());
        boolean hasYangshipin=false;
        for(ReplayProgrammeCandidatePolicy.Candidate candidate:result.get(0).routes){
            if(candidate!=null&&candidate.request!=null
                    &&"yangshipin".equals(candidate.request.resolverId)){
                hasYangshipin=true;
                break;
            }
        }
        assertTrue("independent Yangshipin route must survive the forty-route cap",
                hasYangshipin);
    }

    @Test public void preservesIndependentMiguRouteBeyondFortyLiveBackups(){
        EpgProgrammeEntity programme=row("feed",CHANNEL,"cctv1.cn",1700000000000L,
                1700003600000L,"新闻联播");
        java.util.ArrayList<ReplayProgrammeCatalog.SourceRoute> routes=
                new java.util.ArrayList<>();
        for(int i=0;i<45;i++){
            routes.add(rankedRoute("https://live.example/migu-backup-"+i+".m3u8",
                    "source-"+i,i));
        }
        RoomCatalogueWriter.SourceReplayMetadata migu=
                new RoomCatalogueWriter.SourceReplayMetadata(
                        MiguReplayPolicy.CATCHUP_MODE,MiguReplayPolicy.CATCHUP_SOURCE,
                        "7","","migu:123456789","cctv1.cn","CCTV-1");
        routes.add(new ReplayProgrammeCatalog.SourceRoute(
                "https://cdn.miguvideo.com/live.m3u8?ProgramID=123456789",
                Collections.singleton("china"),migu,90001));

        List<ReplayProgrammeCatalog.Programme> result=ReplayProgrammeCatalog.resolveRows(
                CHANNEL,Collections.singletonList(programme),routes,NOW);

        assertEquals(1,result.size());
        boolean hasMigu=false;
        for(ReplayProgrammeCandidatePolicy.Candidate candidate:result.get(0).routes){
            if(candidate!=null&&candidate.request!=null
                    &&"migu:123456789".equals(candidate.request.providerId)){
                hasMigu=true;
                break;
            }
        }
        assertTrue("independent Migu route must survive the forty-route cap",hasMigu);
    }

    private static ReplayProgrammeCatalog.SourceRoute rankedRoute(
            String url,String owner,int priority){
        RoomCatalogueWriter.SourceReplayMetadata metadata=
                new RoomCatalogueWriter.SourceReplayMetadata("shift","","7",owner,"cctv1.cn","");
        return new ReplayProgrammeCatalog.SourceRoute(url,Collections.singleton("china"),
                metadata,priority);
    }

}