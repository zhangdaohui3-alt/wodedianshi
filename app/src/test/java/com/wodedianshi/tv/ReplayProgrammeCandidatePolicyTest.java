package com.wodedianshi.tv;

import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;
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
    @Test public void expandsOnlyExplicitProviderCatchupIdAndUrlEncodesIt(){
        EpgProgrammeEntity withId=new EpgProgrammeEntity("xmltv-feed","room-channel","cctv1.cn",
                "archive/episode 42",1700000000000L,1700003600000L,"新闻联播","",NOW);
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/a",china(),
                metadata("default","https://archive.example/{catchup-id}.m3u8","7","feed","cctv1.cn"),
                withId,NOW);
        assertTrue(result.isReady());
        assertEquals("https://archive.example/archive%2Fepisode%2042.m3u8",result.endpoint);
    }

    @Test public void rejectsSyntheticCatchupIdTemplate(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/a",china(),
                metadata("default","https://archive.example/{catchup-id}.m3u8","7","feed","cctv1.cn"),
                PROGRAMME,NOW);
        assertEquals(ReplayProgrammeCandidatePolicy.Status.INVALID_CATCHUP_ENDPOINT,result.status);
    }
    @Test public void resolvesMiguNativePlaybackBeginAndEndTemplate(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://migu-gateway.example/608807420",china(),
                metadata("append","playbackbegin={utc}&playbackend={utcend}",
                        "1","migu-playlist","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://migu-gateway.example/608807420?playbackbegin=1700000000&playbackend=1700003600",
                result.endpoint);
    }

    @Test public void resolvesStandardShiftWithoutCustomTemplate(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv1.m3u8",china(),
                metadata("shift","","7","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv1.m3u8?utc=1700000000&lutc=1700004000",result.endpoint);
    }
    @Test public void rejectsUnboundedRetention(){
        assertEquals(ReplayProgrammeCandidatePolicy.Status.INVALID_RETENTION,
                ReplayProgrammeCandidatePolicy.resolve("room-channel","https://live.example/a",china(),
                        metadata("shift","","999","feed","cctv1.cn"),PROGRAMME,NOW).status);
    }

    @Test public void resolvesFlussonicWithoutCustomTemplateInTheChannelList() {
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv/index.m3u8",china(),
                metadata("flussonic","","7","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv/timeshift_rel-4000.m3u8",result.endpoint);
    }

    @Test public void resolvesXtreamWithoutCustomTemplateInTheChannelList() {
        TimeZone previous=TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                    "room-channel","https://xc.example/live/user/pass/12.ts",china(),
                    metadata("xc","","7","xtream-cctv","cctv1.cn"),PROGRAMME,NOW);
            assertTrue(result.isReady());
            assertEquals("https://xc.example/timeshift/user/pass/60/2023-11-14:22-13/12.ts",
                    result.endpoint);
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test public void flussonicTsModeIsExplicitlyAtsArchive() {
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/325/mpegts",china(),
                metadata("fs","","7","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/325/timeshift_abs-1700000000.ts",result.endpoint);
    }
    @Test public void usesKodiFiveDayDefaultWhenExplicitCatchupHasNoRetentionTag(){
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv/index.m3u8",china(),
                metadata("flussonic","","","m3u-cctv","cctv1.cn"),PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv/timeshift_rel-4000.m3u8",result.endpoint);
        assertEquals(NOW-5L*86400000L,result.request.retentionCutoffMillis);
    }

    @Test public void catchupCorrectionAdjustsProviderRequestTimesInHours(){
        RoomCatalogueWriter.SourceReplayMetadata corrected=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","?start={utc}&end={utcend}","7","-4.0","m3u-cctv","cctv1.cn","CCTV-1");
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv1.m3u8",china(),corrected,PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv1.m3u8?start=1699985600&end=1699989200",result.endpoint);
    }

    @Test public void positiveCatchupCorrectionAdjustsTimesByHours(){
        RoomCatalogueWriter.SourceReplayMetadata corrected=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","?start={utc}&end={utcend}","7","+2.5","m3u-cctv","cctv1.cn","CCTV-1");
        ReplayProgrammeCandidatePolicy.Candidate result=ReplayProgrammeCandidatePolicy.resolve(
                "room-channel","https://live.example/cctv1.m3u8",china(),corrected,PROGRAMME,NOW);
        assertTrue(result.isReady());
        assertEquals("https://live.example/cctv1.m3u8?start=1700009000&end=1700012600",result.endpoint);
    }

    @Test public void malformedOrOutOfRangeCatchupCorrectionIsRejected(){
        for(String correction:new String[]{"bad","-12.5","14.5"}){
            RoomCatalogueWriter.SourceReplayMetadata invalid=new RoomCatalogueWriter.SourceReplayMetadata(
                    "shift","","7",correction,"m3u-cctv","cctv1.cn","CCTV-1");
            assertEquals(ReplayProgrammeCandidatePolicy.Status.INVALID_CATCHUP_CORRECTION,
                    ReplayProgrammeCandidatePolicy.resolve("room-channel","https://live.example/a",
                            china(),invalid,PROGRAMME,NOW).status);
        }
    }

    @Test public void explicitInvalidRetentionIsNotReplacedByDefault(){
        assertEquals(ReplayProgrammeCandidatePolicy.Status.INVALID_RETENTION,
                ReplayProgrammeCandidatePolicy.resolve("room-channel","https://live.example/a",china(),
                        metadata("shift","","0","feed","cctv1.cn"),PROGRAMME,NOW).status);
    }

}
