package com.wodedianshi.tv;

import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayProgrammeCandidatePolicyTest {
    private static final long NOW=1700004000000L;
    private static final EpgProgrammeEntity PROGRAMME=new EpgProgrammeEntity(
            "xmltv-feed","room-channel","cctv1.cn",1700000000000L,1700003600000L,
            "新闻联播","",NOW);
    private static RoomCatalogueWriter.SourceReplayMetadata metadata(String mode,String template,
            String days,String owner,String tvgId){
        return new RoomCatalogueWriter.SourceReplayMetadata(mode,template,days,owner,tvgId,"CCTV-1");
    }
    private static Set<String> china(){return new HashSet<>(Collections.singletonList("china"));}

    @Test public void freshValidationMustKeepTheExactRouteSelectedByViewer(){
        ReplayProgrammeCandidatePolicy.Candidate selected=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv1.m3u8",china(),
                metadata("shift","","7","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(ReplayProgrammeCandidatePolicy.matchesSelectedRoute(selected,
                "m3u-cctv",selected.endpoint));
        assertFalse(ReplayProgrammeCandidatePolicy.matchesSelectedRoute(selected,
                "another-provider",selected.endpoint));
        assertFalse(ReplayProgrammeCandidatePolicy.matchesSelectedRoute(selected,
                "m3u-cctv","https://other.example/replay.m3u8"));
        assertFalse(ReplayProgrammeCandidatePolicy.matchesSelectedRoute(null,
                "m3u-cctv",selected.endpoint));
    }

    @Test public void resolvesOnlyExactChinaOwnedSourceAndEpgIdentity(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv1.m3u8",china(),
                metadata("append","?start={utc}&end={utcend}","7","m3u-cctv","cctv1.cn"),
                PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv1.m3u8?start=1700000000&end=1700003600",result.endpoint);
    }
    @Test public void rejectsNonChinaSource(){
        assertEquals(ReplayProgrammeCandidatePolicy.Status.NOT_CHINA_SOURCE,
                ReplayProgrammeCandidatePolicy.resolve("room-channel","https://live.example/a",
                        Collections.singleton("global"),metadata("shift","","7","feed","cctv1.cn"),
                        PROGRAMME,NOW).status);
    }
    @Test public void rejectsAmbiguousOwner(){
        assertEquals(ReplayProgrammeCandidatePolicy.Status.AMBIGUOUS_SOURCE_OWNER,
                ReplayProgrammeCandidatePolicy.resolve("room-channel","https://live.example/a",china(),
                        metadata("append","?start={utc}","7","ambiguous","cctv1.cn"),
                        PROGRAMME,NOW).status);
    }
    @Test public void rejectsEpgIdentityFromAnotherProviderChannel(){
        assertEquals(ReplayProgrammeCandidatePolicy.Status.EPG_ID_MISMATCH,
                ReplayProgrammeCandidatePolicy.resolve("room-channel","https://live.example/a",china(),
                        metadata("shift","","7","feed","cctv2.cn"),PROGRAMME,NOW).status);
    }
    @Test public void rejectsSyntheticCatchupIdTemplate(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/a",china(),
                metadata("default","https://archive.example/{catchup-id}.m3u8","7","feed","cctv1.cn"),
                PROGRAMME,NOW);
        assertEquals(ReplayProgrammeCandidatePolicy.Status.INVALID_CATCHUP_ENDPOINT,result.status);
    }
    @Test public void resolvesStandardShiftWithoutCustomTemplate(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv1.m3u8",china(),
                metadata("shift","","7","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv1.m3u8?utc=1700000000&lutc=1700004000",result.endpoint);
    }

    @Test public void resolvesFlussonicArchiveWithoutExplicitTemplate(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://edge.example/live/index.m3u8?token=abc",china(),
                metadata("flussonic","","7","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://edge.example/live/index-1700000000-3600.m3u8?token=abc",
                result.endpoint);
    }
    @Test public void defaultModeWithoutTemplateUsesStandardShiftFallback(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv1.ts",china(),
                metadata("default","","7","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv1.ts?utc=1700000000&lutc=1700004000",
                result.endpoint);
    }


    @Test public void resolvesXtreamTimeshiftWithoutCustomTemplate(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://panel.example/live/user/pass/12345.ts",china(),
                metadata("xc","","7","m3u-xtream","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://panel.example/streaming/timeshift.php?username=user&password=pass&stream=12345&start=2023-11-15:06-13&duration=60",
                result.endpoint);
    }

    @Test public void rejectsUnboundedRetention(){
        assertEquals(ReplayProgrammeCandidatePolicy.Status.INVALID_RETENTION,
                ReplayProgrammeCandidatePolicy.resolve("room-channel","https://live.example/a",china(),
                        metadata("shift","","999","feed","cctv1.cn"),PROGRAMME,NOW).status);
    }
}
