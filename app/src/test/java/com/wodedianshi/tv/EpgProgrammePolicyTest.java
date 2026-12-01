package com.wodedianshi.tv;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class EpgProgrammePolicyTest {
    @Test public void normalizesAndMergesDuplicateRows(){
        List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
            new EpgProgrammePolicy.Programme(" cctv1 "," 新闻\u200B 联播 ",100L,180L,"短","provider-a","row-a"),
            new EpgProgrammePolicy.Programme("cctv1","新闻 联播",100L,200L,"更完整的节目介绍","provider-a","row-a")));
        assertEquals(1,rows.size());
        assertEquals("新闻 联播",rows.get(0).title);
        assertEquals(200L,rows.get(0).endMillis);
        assertEquals("row-a",rows.get(0).providerProgrammeIdFor("provider-a"));
    }

    @Test public void keepsDifferentChannelsAndStartTimesDistinct(){
        List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
            new EpgProgrammePolicy.Programme("cctv1","新闻",100L,200L,"","provider-a","a"),
            new EpgProgrammePolicy.Programme("cctv1","新闻",300L,400L,"","provider-a","b"),
            new EpgProgrammePolicy.Programme("cctv2","新闻",100L,200L,"","provider-a","c")));
        assertEquals(3,rows.size());
    }

    @Test public void preservesIndependentProgrammeIdsForDifferentProviders(){
        List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
            new EpgProgrammePolicy.Programme("cctv1","同一节目",100L,200L,"","provider-a","id-a"),
            new EpgProgrammePolicy.Programme("cctv1","同一节目",100L,200L,"","provider-b","id-b")));
        assertEquals(1,rows.size());
        assertEquals("id-a",rows.get(0).providerProgrammeIdFor("provider-a"));
        assertEquals("id-b",rows.get(0).providerProgrammeIdFor("provider-b"));
    }

    @Test public void conflictingIdsInvalidateOnlyTheirOwnProviderMapping(){
        List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
            new EpgProgrammePolicy.Programme("cctv1","同一节目",100L,200L,"","provider-a","id-a1"),
            new EpgProgrammePolicy.Programme("cctv1","同一节目",100L,200L,"","provider-a","id-a2"),
            new EpgProgrammePolicy.Programme("cctv1","同一节目",100L,200L,"","provider-b","id-b")));
        assertEquals(1,rows.size());
        assertEquals("",rows.get(0).providerProgrammeIdFor("provider-a"));
        assertEquals("id-b",rows.get(0).providerProgrammeIdFor("provider-b"));
    }

    @Test public void rejectsZeroTimestampForReplayCompatibility(){
        assertTrue(EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
            new EpgProgrammePolicy.Programme("cctv1","节目",0L,200L,"","provider-a","id"))).isEmpty());
    }

    @Test public void returnsImmutableChronologicalRows(){
        List<EpgProgrammePolicy.Programme> rows=EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
            new EpgProgrammePolicy.Programme("cctv1","晚间",300L,400L,"","provider-a","b"),
            new EpgProgrammePolicy.Programme("cctv1","早间",100L,200L,"","provider-a","a")));
        assertEquals(100L,rows.get(0).startMillis);
        try{rows.clear();fail("immutable");}catch(UnsupportedOperationException expected){}
    }
}
