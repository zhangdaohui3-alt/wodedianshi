package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceQualityScorerTest {
    @Test public void resolutionLabelsRankKnownHdAboveSdAndUnknown() {
        assertTrue(SourceQualityScorer.labelScore("https://cdn.example/live/1080p.m3u8")
                > SourceQualityScorer.labelScore("https://cdn.example/live/720p.m3u8"));
        assertTrue(SourceQualityScorer.labelScore("https://cdn.example/live/720p.m3u8")
                > SourceQualityScorer.labelScore("https://cdn.example/live/480i.m3u8"));
        assertTrue(SourceQualityScorer.labelScore("https://cdn.example/live/480i.m3u8")
                > SourceQualityScorer.labelScore("https://cdn.example/live/360p.m3u8"));
        assertTrue(SourceQualityScorer.labelScore("https://cdn.example/live/360p.m3u8")
                > SourceQualityScorer.labelScore("https://cdn.example/live/unknown.m3u8"));
    }

    @Test public void bitrateHintsRankConsistentlyWhenResolutionIsAbsent() {
        assertTrue(SourceQualityScorer.labelScore("https://cdn.example/master_5000.m3u8")
                > SourceQualityScorer.labelScore("https://cdn.example/master_4000.m3u8"));
        assertTrue(SourceQualityScorer.labelScore("https://cdn.example/master_4000.m3u8")
                > SourceQualityScorer.labelScore("https://cdn.example/master_3000.m3u8"));
        assertTrue(SourceQualityScorer.labelScore("https://cdn.example/master_3000.m3u8")
                > SourceQualityScorer.labelScore("https://cdn.example/master_2300.m3u8"));
    }

    @Test public void nullAndUnrecognizedLabelsRemainNeutral() {
        assertEquals(0, SourceQualityScorer.labelScore(null));
        assertEquals(0, SourceQualityScorer.labelScore("https://cdn.example/live/channel.m3u8"));
        assertEquals(0, SourceQualityScorer.labelScore("https://cdn.example/live/1080x.m3u8"));
    }

    @Test public void fullHdAliasesShareTopResolutionTier() {
        int top = SourceQualityScorer.labelScore("https://cdn.example/1080i/live.m3u8");
        assertEquals(top, SourceQualityScorer.labelScore("https://cdn.example/fullhd/live.m3u8"));
        assertEquals(top, SourceQualityScorer.labelScore("https://cdn.example/1080p/live.m3u8"));
    }
}
