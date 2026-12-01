package com.wodedianshi.tv;
import org.junit.Test;import static org.junit.Assert.*;
public class ReplayCapabilityPolicyTest {
 @Test public void requiresExplicitCapabilityAndAllIdentifiers(){
  assertTrue(ReplayCapabilityPolicy.resolve("p","c","r",1000L,true).isEnabled());
  assertFalse(ReplayCapabilityPolicy.resolve("p","c","r",1000L,false).isEnabled());
  assertEquals(ReplayCapabilityPolicy.Status.INVALID_RESOLVER,ReplayCapabilityPolicy.resolve("p","c"," ",1000L,true).status);
  assertEquals(ReplayCapabilityPolicy.Status.INVALID_RETENTION,ReplayCapabilityPolicy.resolve("p","c","r",0L,true).status);
 }
}
