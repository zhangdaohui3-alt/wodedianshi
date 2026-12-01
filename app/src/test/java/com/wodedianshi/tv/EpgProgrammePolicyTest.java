package com.wodedianshi.tv;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class EpgProgrammePolicyTest {
    @Test public void normalizesWhitespaceAndInvisibleCharacters() {
        List<EpgProgrammePolicy.Programme> result = EpgProgrammePolicy.normalizeAndMerge(
                Collections.singletonList(new EpgProgrammePolicy.Programme(
                        "  cctv1  ", "  新闻\u200B  联播  ", 100L, 200L, "  今日   要闻 ", " p1 ")));
        assertEquals(1, result.size());
        assertEquals("cctv1", result.get(0).channelId);
        assertEquals("新闻 联播", result.get(0).title);
        assertEquals("今日 要闻", result.get(0).description);
        assertEquals("p1", result.get(0).providerProgrammeId);
    }

    @Test public void mergesDuplicateRowsForSameResolvedChannelAndStart() {
        List<EpgProgrammePolicy.Programme> result = EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
                new EpgProgrammePolicy.Programme("cctv1", "新闻联播", 100L, 180L, "新闻", "a"),
                new EpgProgrammePolicy.Programme("cctv1", " 新闻联播 ", 100L, 200L, "晚间新闻节目介绍", "b")));
        assertEquals(1, result.size());
        assertEquals(200L, result.get(0).endMillis);
        assertEquals("晚间新闻节目介绍", result.get(0).description);
    }

    @Test public void doesNotMergeSameTitleAtDifferentTimesOrChannels() {
        List<EpgProgrammePolicy.Programme> result = EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
                new EpgProgrammePolicy.Programme("cctv1", "新闻", 100L, 200L, "", ""),
                new EpgProgrammePolicy.Programme("cctv1", "新闻", 300L, 400L, "", ""),
                new EpgProgrammePolicy.Programme("cctv2", "新闻", 100L, 200L, "", "")));
        assertEquals(3, result.size());
    }

    @Test public void rejectsRowsWithoutStableChannelTitleOrValidInterval() {
        List<EpgProgrammePolicy.Programme> result = EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
                null,
                new EpgProgrammePolicy.Programme("", "新闻", 1L, 2L, "", ""),
                new EpgProgrammePolicy.Programme("cctv1", " ", 1L, 2L, "", ""),
                new EpgProgrammePolicy.Programme("cctv1", "新闻", -1L, 2L, "", ""),
                new EpgProgrammePolicy.Programme("cctv1", "新闻", 2L, 2L, "", ""),
                new EpgProgrammePolicy.Programme("cctv1", "新闻", 3L, 2L, "", "")));
        assertTrue(result.isEmpty());
    }

    @Test public void outputIsChronologicalAndStableForEqualStart() {
        List<EpgProgrammePolicy.Programme> result = EpgProgrammePolicy.normalizeAndMerge(Arrays.asList(
                new EpgProgrammePolicy.Programme("cctv2", "乙", 100L, 200L, "", ""),
                new EpgProgrammePolicy.Programme("cctv1", "丙", 300L, 400L, "", ""),
                new EpgProgrammePolicy.Programme("cctv1", "甲", 100L, 200L, "", "")));
        assertEquals("cctv1", result.get(0).channelId);
        assertEquals("cctv2", result.get(1).channelId);
        assertEquals(300L, result.get(2).startMillis);
    }

    @Test(expected = UnsupportedOperationException.class)
    public void resultCannotBeMutatedByConsumers() {
        EpgProgrammePolicy.normalizeAndMerge(Collections.singletonList(
                new EpgProgrammePolicy.Programme("cctv1", "新闻", 1L, 2L, "", "")))
                .clear();
    }
}
