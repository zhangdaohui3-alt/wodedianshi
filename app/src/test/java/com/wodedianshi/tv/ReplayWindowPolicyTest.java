package com.wodedianshi.tv;
import org.junit.Test;import static org.junit.Assert.*;
public class ReplayWindowPolicyTest {
 @Test public void clipsProgrammeToRetentionAndNow(){
  ReplayWindowPolicy.Window w=ReplayWindowPolicy.resolve(100L,10L,120L,50L,true);
  assertTrue(w.isAvailable());assertEquals(50L,w.startMillis);assertEquals(100L,w.endMillis);
 }
 @Test public void rejectsFutureAndExpiredProgramme(){
  assertEquals(ReplayWindowPolicy.Status.PROGRAMME_NOT_STARTED,ReplayWindowPolicy.resolve(100L,100L,120L,50L,true).status);
  assertEquals(ReplayWindowPolicy.Status.OUTSIDE_RETENTION,ReplayWindowPolicy.resolve(100L,10L,40L,50L,true).status);
 }
}
