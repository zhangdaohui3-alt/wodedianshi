package com.wodedianshi.tv;
import org.junit.Test; import static org.junit.Assert.*;
public class ReplayRequestPolicyTest {
 @Test public void clipsToCurrentTimeAndNormalizesIds(){ ReplayRequestPolicy.Request r=ReplayRequestPolicy.create(" p "," c "," g ",90000,120000,100000,60000); assertEquals(ReplayRequestPolicy.Status.READY,r.status); assertEquals("p",r.resolverId); assertEquals(90000,r.requestStartMillis); assertEquals(100000,r.requestEndMillis); }
 @Test public void clipsOldStartToRetention(){ ReplayRequestPolicy.Request r=ReplayRequestPolicy.create("p","c","g",10000,50000,100000,60000); assertTrue(r.isReady()); assertEquals(40000,r.retentionCutoffMillis); assertEquals(40000,r.requestStartMillis); assertEquals(50000,r.requestEndMillis); }
 @Test public void rejectsOutsideRetention(){ ReplayRequestPolicy.Request r=ReplayRequestPolicy.create("p","c","g",10000,30000,100000,60000); assertEquals(ReplayRequestPolicy.Status.OUTSIDE_RETENTION,r.status); assertEquals(0,r.requestStartMillis); }
 @Test public void rejectsFutureProgramme(){ assertEquals(ReplayRequestPolicy.Status.FUTURE_PROGRAMME,ReplayRequestPolicy.create("p","c","g",110000,120000,100000,60000).status); }
 @Test public void rejectsMissingIdentityAndInvalidBounds(){ assertEquals(ReplayRequestPolicy.Status.INVALID_RESOLVER,ReplayRequestPolicy.create("","c","g",1,2,3,1).status); assertEquals(ReplayRequestPolicy.Status.INVALID_CHANNEL,ReplayRequestPolicy.create("p"," ","g",1,2,3,1).status); assertEquals(ReplayRequestPolicy.Status.INVALID_PROGRAMME,ReplayRequestPolicy.create("p","c",null,1,2,3,1).status); assertEquals(ReplayRequestPolicy.Status.INVALID_TIME_RANGE,ReplayRequestPolicy.create("p","c","g",0,2,3,1).status); assertEquals(ReplayRequestPolicy.Status.INVALID_RETENTION,ReplayRequestPolicy.create("p","c","g",1,2,3,0).status); }
 @Test public void neverExtendsPastProgrammeEnd(){ ReplayRequestPolicy.Request r=ReplayRequestPolicy.create("p","c","g",40000,60000,100000,120000); assertTrue(r.isReady()); assertEquals(60000,r.requestEndMillis); }
 @Test public void partiallyExpiredProgrammeIsBounded(){ ReplayRequestPolicy.Request r=ReplayRequestPolicy.create("p","c","g",10000,80000,100000,60000); assertTrue(r.isReady()); assertEquals(40000,r.requestStartMillis); assertEquals(80000,r.requestEndMillis); }

 @Test public void replayWindowUsesLongestValidProviderRetention(){
  java.util.List<String> days=java.util.Arrays.asList("1","3","7","bad","0","366");
  assertEquals(1000000L-7L*86400000L,ReplayRequestPolicy.windowStartMillis(1000000L,days));
 }
 @Test public void replayWindowFallsBackToOneDayWhenNoValidRetention(){
  assertEquals(1000000L-86400000L,ReplayRequestPolicy.windowStartMillis(1000000L,
      java.util.Arrays.asList("","bad","0","366")));
 }
 @Test public void replayWindowRejectsInvalidCurrentTime(){
  assertEquals(0L,ReplayRequestPolicy.windowStartMillis(0L,java.util.Arrays.asList("7")));
 }
 @Test public void replayWindowRecognizesGeneratedArchiveModes(){
  assertTrue(ReplayRequestPolicy.hasReplayWindow("shift",""));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("timeshift",""));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("fs",""));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("flussonic-hls",""));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("flussonic-ts",""));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("xc",""));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("xtream",""));
 }
 @Test public void replayWindowRequiresExplicitTemplateForDefaultAndAppend(){
  assertFalse(ReplayRequestPolicy.hasReplayWindow("default",""));
  assertFalse(ReplayRequestPolicy.hasReplayWindow("append",""));
  assertFalse(ReplayRequestPolicy.hasReplayWindow("vod","https://archive.example/{utc}.m3u8"));
  assertFalse(ReplayRequestPolicy.hasReplayWindow("unknown","?start={utc}"));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("default","https://archive.example/{utc}.m3u8"));
  assertTrue(ReplayRequestPolicy.hasReplayWindow("append","?start={utc}"));
 }

}
