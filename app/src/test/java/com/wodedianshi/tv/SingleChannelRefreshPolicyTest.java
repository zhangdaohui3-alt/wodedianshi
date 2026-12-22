package com.wodedianshi.tv;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class SingleChannelRefreshPolicyTest {
    @Test public void formerEightRouteCeilingKeepsFourSafeRecoverySlots(){
        int maximum=SingleChannelRefreshPolicy.MAX_SOURCES_PER_CHANNEL;
        assertEquals(12,maximum);
        assertEquals(4,SingleChannelRefreshPolicy.candidateSlotsNeeded(8,maximum,0));
        assertEquals(6,SingleChannelRefreshPolicy.candidateSlotsNeeded(8,maximum,2));
        assertEquals(6,SingleChannelRefreshPolicy.candidateSlotsNeeded(6,maximum,0));
        assertEquals(0,SingleChannelRefreshPolicy.candidateSlotsNeeded(12,maximum,0));
        assertEquals(0,SingleChannelRefreshPolicy.candidateSlotsNeeded(13,maximum,0));
    }

    @Test public void recoveryAddsVerifiedRoutesWithoutEvictingUncertainOldRoutes(){
        java.util.List<String> old=Arrays.asList("https://a.example/live","https://b.example/live",
            "https://c.example/live","https://d.example/live","https://e.example/live",
            "https://f.example/live","https://g.example/live","https://h.example/live");
        java.util.List<String> recovered=SingleChannelRefreshPolicy.planRefresh(old,
            Arrays.asList("https://i.example/live","https://j.example/live","https://k.example/live",
                "https://l.example/live"),SingleChannelRefreshPolicy.MAX_SOURCES_PER_CHANNEL,
            old.get(0),old.get(0),old.get(0),Collections.emptySet(),null);
        assertEquals(12,recovered.size());
        assertEquals(old,recovered.subList(0,8));
    }

    @Test public void activePlaybackUsesOneShortProbePerRoute(){
        assertEquals(1,SingleChannelRefreshPolicy.routeProbeAttempts(true));
        assertEquals(5_000L,SingleChannelRefreshPolicy.routeProbeTimeoutMs(true));
        assertEquals(SourceMaintenanceRetentionPolicy.FAILURES_BEFORE_RETIREMENT,
            SingleChannelRefreshPolicy.routeProbeAttempts(false));
        assertEquals(7_500L,SingleChannelRefreshPolicy.routeProbeTimeoutMs(false));
    }

    @org.junit.Test public void refreshDeadlineAppliesThroughoutRequest(){
        org.junit.Assert.assertFalse(SingleChannelRefreshPolicy.requestExpired(89999L,90000L));
        org.junit.Assert.assertTrue(SingleChannelRefreshPolicy.requestExpired(90000L,90000L));
        org.junit.Assert.assertTrue(SingleChannelRefreshPolicy.requestExpired(90001L,90000L));
        org.junit.Assert.assertFalse(SingleChannelRefreshPolicy.shouldCancelRequest(false,7,7,89999L,90000L));
        org.junit.Assert.assertTrue(SingleChannelRefreshPolicy.shouldCancelRequest(false,7,7,90000L,90000L));
        org.junit.Assert.assertTrue(SingleChannelRefreshPolicy.shouldCancelRequest(true,7,7,1000L,90000L));
        org.junit.Assert.assertTrue(SingleChannelRefreshPolicy.shouldCancelRequest(false,7,8,1000L,90000L));
    }

    @Test public void explicitCurrentChannelRefreshMayRunDuringUnstablePlayback(){
        assertTrue(SingleChannelRefreshPolicy.mayProbeDuringPlayback(true,true,false));
        assertTrue(SingleChannelRefreshPolicy.mayProbeDuringPlayback(true,true,true));
        assertTrue(SingleChannelRefreshPolicy.mayProbeDuringPlayback(true,false,false));
        assertFalse(SingleChannelRefreshPolicy.mayProbeDuringPlayback(false,true,false));
        assertTrue(SingleChannelRefreshPolicy.mayProbeDuringPlayback(false,true,true));
        assertTrue(SingleChannelRefreshPolicy.mayProbeDuringPlayback(false,false,false));
    }

    private boolean match(String n,String g,String id,String guide,String n2,String g2,String id2,String guide2){
        return SingleChannelRefreshPolicy.matchesStation(n,g,id,guide,n2,g2,id2,guide2);
    }
    @Test public void recognizedNationalStationsMustAgreeAcrossMetadata(){
        assertTrue(match("CCTV-2","央视","","","中央二套","央视","",""));
        assertTrue(match("CCTV-12","央视","","","中央电视台十二套","央视","",""));
        assertFalse(match("CCTV-2","央视","","","中央二套专题","央视","",""));
        assertFalse(match("CCTV-2","央视","","","中央二套","央视","","CCTV-3"));
        assertFalse(match("CCTV-2","央视","","","CCTV-3","央视","",""));
        assertFalse(match("CCTV-2","央视","","","CCTV-2","央视","","CCTV-3"));
        assertFalse(match("CCTV-4","央视","","","CCTV-4 Asia","央视","",""));
        assertFalse(match("湖南卫视","卫视","","","湖南卫视","香港","",""));
    }
    @Test public void localAndGenericIdentityIsConservative(){
        assertTrue(match("深圳新闻","广东","","","深圳新闻","广东","",""));
        assertFalse(match("深圳新闻","广东","","","深圳综合","广东","",""));
        assertFalse(match("福州新闻","福建","news.fuzhou","",
            "福州新闻","江西","news.fuzhou",""));
        assertFalse(match("新闻综合","地方台","","","新闻综合","地方台","",""));
        assertFalse(match("Local News","美国","local.news","",
            "Local News","美国","local.news",""));
        assertTrue(match("Example Music","国际","example.music","",
            "Example Music","国际","example.music",""));
        assertFalse(match("Example Music","国际","example.music","",
            "Other Music","国际","example.music",""));
        assertFalse(match("Example Music","香港","example.music","",
            "Example Music","台湾","example.music",""));
    }

    @Test public void contradictoryGeographyNeverFallsBackToSharedEpgId(){
        assertNull(ChannelNamePolicy.localProvinceEvidence("河北 Fuzhou News"));
        assertNull(ChannelNamePolicy.localProvinceEvidence("江西 福州新闻"));
        assertEquals("",ChannelNamePolicy.localProvinceEvidence("Fuzhou News"));
        assertEquals("福建",ChannelNamePolicy.localProvinceEvidence("福建 Fuzhou News"));
        assertFalse(match("Fuzhou News","河北","news.fuzhou","",
            "Fuzhou News","河北","news.fuzhou",""));
        assertFalse(match("Fuzhou News","福建","news.fuzhou","",
            "Fuzhou News","河北","news.fuzhou",""));
        assertTrue(match("泰州新闻","江苏","","","泰州新闻","江苏","",""));
    }

    @Test public void sameProvinceConflictingCityEvidenceRejectsRefresh(){
        assertEquals("深圳",ChannelNamePolicy.localCityEvidence("深圳新闻 Shenzhen News","广东"));
        assertEquals("深圳",ChannelNamePolicy.localCityEvidence("Shenzhen News","广东"));
        assertNull(ChannelNamePolicy.localCityEvidence("深圳新闻 Guangzhou News","广东"));
        assertNull(ChannelNamePolicy.localCityEvidence("深圳新闻 广州新闻","广东"));
        assertNull(ChannelNamePolicy.localCityEvidence("Shenzhen News Guangzhou News","广东"));
        assertFalse(match("深圳新闻","广东","news.shenzhen","",
            "深圳新闻","广东","news.shenzhen","Guangzhou News"));
        assertFalse(match("深圳新闻","广东","news.shenzhen","Guangzhou News",
            "深圳新闻","广东","news.shenzhen","Guangzhou News"));
        assertTrue(match("深圳新闻","广东","news.shenzhen","Shenzhen News",
            "深圳新闻","广东","news.shenzhen","Shenzhen News"));
    }

    @Test public void preparedStationMatcherCanReuseTargetWithoutCrossStationContamination(){
        SingleChannelRefreshPolicy.StationMatcher national=new SingleChannelRefreshPolicy.StationMatcher("CCTV-2","央视","","");
        assertFalse(national.matches("CCTV-3","央视","",""));
        assertTrue(national.matches("中央二套","央视","",""));
        assertFalse(national.matches("CCTV-2","央视","","CCTV-3"));
        assertTrue(national.matches("CCTV-2","央视","",""));
        SingleChannelRefreshPolicy.StationMatcher local=new SingleChannelRefreshPolicy.StationMatcher("深圳新闻","广东","news.shenzhen","");
        assertFalse(local.matches("深圳新闻","广东","news.shenzhen","Guangzhou News"));
        assertTrue(local.matches("深圳新闻","广东","news.shenzhen","Shenzhen News"));
        assertFalse(local.matches("广州新闻","广东","news.shenzhen",""));
        assertTrue(local.matches("深圳新闻","广东","news.shenzhen",""));
    }

    @Test public void appendOnlyUsesFreeSlotsInVerifiedQualityOrder(){
        java.util.List<String> old=Arrays.asList("https://a.example/live","https://b.example/live");
        assertEquals(Arrays.asList("https://c.example/live","https://d.example/live"),
            SingleChannelRefreshPolicy.appendCandidates(old,Arrays.asList(
                "https://A.example:443/live","https://c.example/live","https://c.example/live",
                "file:///bad","https:///bad","https://d.example/live","https://e.example/live"),4));
        assertEquals(Arrays.asList("https://a.example/live","https://b.example/live"),old);
    }
    @Test public void refreshUsesSameStrictUrlValidationAndDeduplicationAsAppend(){
        java.util.List<String> existing=java.util.Arrays.asList("https://example.invalid/old");
        java.util.List<String> candidates=java.util.Arrays.asList(null,"ftp://example.invalid/file",
            "https:///no-host","https://bad host/live","https://example.invalid/old",
            "https://example.invalid/new","https://example.invalid/new","http://example.invalid/second");
        assertFalse(SingleChannelRefreshPolicy.validCandidateUrl(null));
        assertFalse(SingleChannelRefreshPolicy.validCandidateUrl("https:///no-host"));
        assertFalse(SingleChannelRefreshPolicy.validCandidateUrl("https://bad host/live"));
        assertTrue(SingleChannelRefreshPolicy.validCandidateUrl("https://example.invalid/new"));
        java.util.List<String> expected=new java.util.ArrayList<>(existing);
        expected.addAll(SingleChannelRefreshPolicy.appendCandidates(existing,candidates,3));
        assertEquals(java.util.Arrays.asList("https://example.invalid/old","https://example.invalid/new",
            "http://example.invalid/second"),expected);
        assertEquals(expected,SingleChannelRefreshPolicy.planRefresh(existing,candidates,3,
            existing.get(0),existing.get(0),existing.get(0),java.util.Collections.emptySet(),null));
    }

    @Test public void recoveryRequiresThreeConclusiveFailuresAndSuccessResetsStreak(){
        int streak=0;
        streak=SourceMaintenanceRetentionPolicy.nextFailureStreak(streak,false);
        assertEquals(1,streak);
        streak=SourceMaintenanceRetentionPolicy.nextFailureStreak(streak,false);
        assertEquals(2,streak);
        streak=SourceMaintenanceRetentionPolicy.nextFailureStreak(streak,true);
        assertEquals(0,streak);
        streak=SourceMaintenanceRetentionPolicy.nextFailureStreak(streak,false);
        streak=SourceMaintenanceRetentionPolicy.nextFailureStreak(streak,false);
        streak=SourceMaintenanceRetentionPolicy.nextFailureStreak(streak,false);
        assertEquals(SourceMaintenanceRetentionPolicy.FAILURES_BEFORE_RETIREMENT,streak);
    }

    @Test public void fullOrEmptyRefreshDoesNotRemoveAnyExistingRoute(){
        assertTrue(SingleChannelRefreshPolicy.appendCandidates(
            Arrays.asList("https://a.example/live","https://b.example/live"),
            Collections.singletonList("https://new.example/live"),2).isEmpty());
        assertTrue(SingleChannelRefreshPolicy.appendCandidates(
            Collections.singletonList("https://a.example/live"),Collections.emptyList(),8).isEmpty());
    }
    @Test public void fullRefreshReplacesOnlyFailedLowerQualityUnprotectedSlots(){
        String primary="https://primary.example/live", selected="https://selected.example/live",
            playing="https://playing.example/live", failed="https://failed.example/live",
            good="https://good.example/live", fresh="https://fresh.example/live";
        java.util.List<String> old=Arrays.asList(primary,selected,playing,failed,good);
        java.util.Set<String> eligible=new java.util.HashSet<>(Arrays.asList(primary,selected,playing,failed));
        java.util.Comparator<String> bestFirst=java.util.Comparator.comparingInt(url->url.equals(fresh)?0:1);
        assertEquals(Arrays.asList(primary,selected,playing,fresh,good),
            SingleChannelRefreshPolicy.planRefresh(old,Arrays.asList(fresh,good),5,primary,selected,playing,eligible,bestFirst));
        assertEquals(old,SingleChannelRefreshPolicy.planRefresh(old,Collections.singletonList(fresh),5,
            primary,selected,playing,Collections.emptySet(),bestFirst));
        assertEquals(old,SingleChannelRefreshPolicy.planRefresh(old,Collections.singletonList(fresh),5,
            primary,selected,playing,eligible,bestFirst.reversed()));
        assertEquals(Arrays.asList(primary,selected,playing,failed,good,fresh),
            SingleChannelRefreshPolicy.planRefresh(old,Collections.singletonList(fresh),6,
                primary,selected,playing,eligible,bestFirst));
        // Once explicit recovery has stopped playback and the selected backup
        // has three independent failures, it is no longer pinned against repair.
        assertEquals(Arrays.asList(primary,fresh,playing,failed,good),
            SingleChannelRefreshPolicy.planRefresh(old,Collections.singletonList(fresh),5,
                primary,"","",Collections.singleton(
                    SourceSelectionPolicy.endpointKey(selected)),bestFirst));
        assertEquals(old,SingleChannelRefreshPolicy.planRefresh(old,Collections.singletonList("https://FAILED.example:443/live"),5,
            primary,selected,playing,eligible,bestFirst));
        assertEquals(Arrays.asList(primary,selected,playing,failed,good),old);
    }

}
