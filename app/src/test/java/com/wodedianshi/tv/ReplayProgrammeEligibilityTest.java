package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayProgrammeEligibilityTest {
    private EpgProgrammePolicy.Programme programme(String channel,String providerId){
        return new EpgProgrammePolicy.Programme(channel,"新闻联播",1000L,5000L,"","provider-a",providerId);
    }
    private ReplayCapabilityPolicy.Capability capability(String channel,boolean enabled){
        return ReplayCapabilityPolicy.resolve("provider-a",channel,"resolver-a",10000L,enabled);
    }
    @Test public void combinesProgrammeCapabilityAndRetentionIntoEligibleRequest(){
        ReplayProgrammeEligibility.Result r=ReplayProgrammeEligibility.evaluate(programme("cctv1","epg-row-7"),capability("cctv1",true),4000L);
        assertTrue(r.isEligible());assertEquals("provider-a",r.eligible.providerId);
        assertEquals("resolver-a",r.eligible.resolverId);assertEquals("cctv1",r.eligible.channelId);
        assertEquals("epg-row-7",r.eligible.programmeId);assertEquals(1000L,r.eligible.replayStartMillis);
        assertEquals(4000L,r.eligible.replayEndMillis);
    }
    @Test public void rejectsEpgWithoutExplicitChannelCapability(){
        assertEquals(ReplayProgrammeEligibility.Status.CAPABILITY_DISABLED,
                ReplayProgrammeEligibility.evaluate(programme("cctv1","id"),capability("cctv1",false),4000L).status);
    }
    @Test public void rejectsCapabilityForDifferentChannel(){
        assertEquals(ReplayProgrammeEligibility.Status.CHANNEL_MISMATCH,
                ReplayProgrammeEligibility.evaluate(programme("cctv1","id"),capability("cctv2",true),4000L).status);
    }
    @Test public void rejectsProgrammeWithoutProviderIdentity(){
        EpgProgrammePolicy.Programme p=new EpgProgrammePolicy.Programme("cctv1","新闻",1000L,5000L,""," ");
        assertEquals(ReplayProgrammeEligibility.Status.MISSING_PROVIDER_PROGRAMME_ID,
                ReplayProgrammeEligibility.evaluate(p,capability("cctv1",true),4000L).status);
    }
    @Test public void allowsTimeTemplateM3uCatchupWithoutProviderEpisodeId(){
        EpgProgrammePolicy.Programme p=new EpgProgrammePolicy.Programme(
                "cctv1","新闻联播",1000L,5000L,"","");
        ReplayCapabilityPolicy.Capability m3u=ReplayCapabilityPolicy.resolve(
                "provider-a","cctv1",M3uCatchupProviderResolver.RESOLVER_ID,10000L,true);
        ReplayProgrammeEligibility.Result result=ReplayProgrammeEligibility.evaluate(p,m3u,4000L);
        assertTrue(result.isEligible());
        assertEquals("xmltv:cctv1|1000|新闻联播",result.eligible.programmeId);
        assertEquals("cctv1|1000|新闻联播",result.eligible.programmeIdentity);
    }
    @Test public void rejectsOutsideRetentionAndFutureProgramme(){
        assertEquals(ReplayProgrammeEligibility.Status.WINDOW_UNAVAILABLE,
                ReplayProgrammeEligibility.evaluate(programme("cctv1","id"),capability("cctv1",true),20000L).status);
        EpgProgrammePolicy.Programme future=new EpgProgrammePolicy.Programme("cctv1","新闻",5000L,9000L,"","provider-a","id");
        assertEquals(ReplayProgrammeEligibility.Status.WINDOW_UNAVAILABLE,
                ReplayProgrammeEligibility.evaluate(future,capability("cctv1",true),4000L).status);
    }
}
