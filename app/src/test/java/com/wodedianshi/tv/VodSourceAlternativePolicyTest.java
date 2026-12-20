package com.wodedianshi.tv;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class VodSourceAlternativePolicyTest {
    @Test public void acceptsOnlyProviderKindsHandledByCrossSourceExecutor() {
        assertTrue(VodSourceAlternativePolicy.isSupportedProviderIdentifier("cms:site:123"));
        assertTrue(VodSourceAlternativePolicy.isSupportedProviderIdentifier("t4:site:123"));
        assertTrue(VodSourceAlternativePolicy.isSupportedProviderIdentifier("spider:site:vod-1"));
        assertFalse(VodSourceAlternativePolicy.isSupportedProviderIdentifier("unknown:site:123"));
        assertFalse(VodSourceAlternativePolicy.isSupportedProviderIdentifier("spider:site"));
        assertFalse(VodSourceAlternativePolicy.isSupportedProviderIdentifier("spider::vod-1"));
        assertFalse(VodSourceAlternativePolicy.isSupportedProviderIdentifier("cms:"));
        assertFalse(VodSourceAlternativePolicy.isSupportedProviderIdentifier(null));
    }

    @Test public void snapshotAndExecutorEligibilityRequireEpisodeIdentity() {
        List<String> identifiers = Arrays.asList("unknown:source:1", "cms:source:episode");
        assertTrue(VodSourceAlternativePolicy.hasAttemptable(identifiers, "第 01 集"));
        assertFalse(VodSourceAlternativePolicy.hasAttemptable(identifiers, ""));
        assertFalse(VodSourceAlternativePolicy.hasAttemptable(
                Collections.singletonList("unknown:source:1"), "第01集"));
        assertFalse(VodSourceAlternativePolicy.hasAttemptable(null, "第01集"));
    }

    @Test public void episodeNormalizationMatchesExecutorRules() {
        assertTrue(VodSourceAlternativePolicy.hasAttemptable(
                Collections.singletonList("spider:site:vod-1"), " 第01集（上） "));
        assertFalse(VodSourceAlternativePolicy.hasAttemptable(
                Collections.singletonList("spider:site:vod-1"), "   "));
    }

    @Test public void afterReturnsOnlyUnvisitedCandidatesInOrder() {
        List<String> candidates = Arrays.asList("a", "b", "c", "d");
        assertEquals(Arrays.asList("c", "d"), VodSourceAlternativePolicy.after(candidates, 1));
        assertTrue(VodSourceAlternativePolicy.after(candidates, 3).isEmpty());
        assertTrue(VodSourceAlternativePolicy.after(candidates, -1).isEmpty());
    }

    @Test public void nullEntriesDoNotBecomeExecutableCandidates() {
        assertFalse(VodSourceAlternativePolicy.hasAttemptable(
                Arrays.asList(null, "", "not-a-provider"), "第01集"));
        assertTrue(VodSourceAlternativePolicy.hasAttemptable(
                Arrays.asList(null, "t4:provider:item"), "第01集"));
    }
}
