package com.wodedianshi.tv;
import org.junit.Test;import java.util.Arrays;import java.util.List;import static org.junit.Assert.*;
public class EpgProgrammePolicyTest {
 @Test public void normalizesAndMergesDuplicateRows(){
  List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
   new EpgProgrammePolicy.Programme(" cctv1 "," 新闻\u200B 联播 ",100L,180L,"短","a"),
   new EpgProgrammePolicy.Programme("cctv1","新闻 联播",100L,200L,"更完整的节目介绍","b")));
  assertEquals(1,rows.size());assertEquals("新闻 联播",rows.get(0).title);assertEquals(200L,rows.get(0).endMillis);
 }
 @Test public void keepsDifferentChannelsAndStartTimesDistinct(){
  List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
   new EpgProgrammePolicy.Programme("cctv1","新闻",100L,200L,"","a"),
   new EpgProgrammePolicy.Programme("cctv1","新闻",300L,400L,"","b"),
   new EpgProgrammePolicy.Programme("cctv2","新闻",100L,200L,"","c")));
  assertEquals(3,rows.size());
 }
 @Test public void conflictingProviderProgrammeIdsAreNeverGuessed(){\n  List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(\n   new EpgProgrammePolicy.Programme("cctv1","同一节目",100L,200L,"","provider-row-a"),\n   new EpgProgrammePolicy.Programme("cctv1","同一节目",100L,200L,"","provider-row-b")));\n  assertEquals(1,rows.size());assertEquals("",rows.get(0).providerProgrammeId);\n }\n @Test public void rejectsZeroTimestampForReplayCompatibility(){\n  assertTrue(EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(\n   new EpgProgrammePolicy.Programme("cctv1","节目",0L,200L,"","id"))).isEmpty());\n }\n @Test public void returnsImmutableChronologicalRows(){
  List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
   new EpgProgrammePolicy.Programme("cctv1","晚间",300L,400L,"","b"),
   new EpgProgrammePolicy.Programme("cctv1","早间",100L,200L,"","a")));
  assertEquals(100L,rows.get(0).startMillis);
  try{rows.clear();fail("immutable");}catch(UnsupportedOperationException expected){}
 }
}
