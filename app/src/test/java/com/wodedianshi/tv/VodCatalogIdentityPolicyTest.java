package com.wodedianshi.tv;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class VodCatalogIdentityPolicyTest {
    private VodCatalogIdentityPolicy.Candidate candidate(
            VodCatalogIdentityPolicy.MediaType type, String title, int year, long runtime,
            Map<String, String> ids, String... aliases) {
        return new VodCatalogIdentityPolicy.Candidate(type, title,
                Arrays.asList(aliases), year, runtime, ids);
    }

    @Test public void sameWorkAcrossProvidersMergesBySharedExternalId() {
        Map<String, String> leftIds = Collections.singletonMap("tmdb", "12345");
        Map<String, String> rightIds = Collections.singletonMap("TMDb", "12345");
        assertTrue(VodCatalogIdentityPolicy.canMerge(
                candidate(VodCatalogIdentityPolicy.MediaType.MOVIE, "原片名", 1994, 156, leftIds),
                candidate(VodCatalogIdentityPolicy.MediaType.MOVIE, "Different localized title", 2020, 90, rightIds)));
    }

    @Test public void titleFallbackRequiresSameTypeYearAndCompatibleRuntime() {
        VodCatalogIdentityPolicy.Candidate a = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "霸王别姬", 1993, 171,
                Collections.<String, String>emptyMap(), "Farewell My Concubine");
        VodCatalogIdentityPolicy.Candidate b = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "Farewell, My Concubine", 1993, 172,
                Collections.<String, String>emptyMap(), "霸王别姬");
        assertTrue(VodCatalogIdentityPolicy.canMerge(a, b));
    }

    @Test public void remakesAndDifferentMediaTypesNeverMergeByTitleAlone() {
        VodCatalogIdentityPolicy.Candidate original = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "Dune", 1984, 137,
                Collections.<String, String>emptyMap());
        VodCatalogIdentityPolicy.Candidate remake = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "Dune", 2021, 155,
                Collections.<String, String>emptyMap());
        VodCatalogIdentityPolicy.Candidate series = candidate(
                VodCatalogIdentityPolicy.MediaType.SERIES, "Dune", 2021, 50,
                Collections.<String, String>emptyMap());
        assertFalse(VodCatalogIdentityPolicy.canMerge(original, remake));
        assertFalse(VodCatalogIdentityPolicy.canMerge(remake, series));
    }

    @Test public void missingYearAndConflictingRuntimeDoNotCauseUnsafeMerge() {
        VodCatalogIdentityPolicy.Candidate noYearA = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "The Host", 0, 120,
                Collections.<String, String>emptyMap());
        VodCatalogIdentityPolicy.Candidate noYearB = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "The Host", 0, 121,
                Collections.<String, String>emptyMap());
        VodCatalogIdentityPolicy.Candidate longCut = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "The Host", 2006, 119,
                Collections.<String, String>emptyMap());
        VodCatalogIdentityPolicy.Candidate shortCut = candidate(
                VodCatalogIdentityPolicy.MediaType.MOVIE, "The Host", 2006, 70,
                Collections.<String, String>emptyMap());
        assertFalse(VodCatalogIdentityPolicy.canMerge(noYearA, noYearB));
        assertFalse(VodCatalogIdentityPolicy.canMerge(longCut, shortCut));
    }

    @Test public void titleNormalizationKeepsCjkAndRemovesPunctuation() {
        assertEquals("霸王别姬", VodCatalogIdentityPolicy.normalizeTitle(" 霸王·别姬！ "));
        assertEquals("farewellmyconcubine",
                VodCatalogIdentityPolicy.normalizeTitle("Farewell, My Concubine"));
    }

    @Test public void unknownTypeDoesNotAutoMerge() {
        VodCatalogIdentityPolicy.Candidate a = candidate(
                VodCatalogIdentityPolicy.MediaType.UNKNOWN, "Same", 2020, 100,
                Collections.<String, String>emptyMap());
        assertFalse(VodCatalogIdentityPolicy.canMerge(a, a));
    }
}
