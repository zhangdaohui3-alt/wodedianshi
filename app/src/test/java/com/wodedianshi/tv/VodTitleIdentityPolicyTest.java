package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodTitleIdentityPolicyTest {
    @Test public void preservesDifferentReleaseYears() {
        assertEquals("movie1995", VodTitleIdentityPolicy.normalize("Movie (1995)"));
        assertEquals("movie2024", VodTitleIdentityPolicy.normalize("Movie [2024]"));
        assertNotEquals(VodTitleIdentityPolicy.normalize("Movie (1995)"),
                VodTitleIdentityPolicy.normalize("Movie (2024)"));
    }

    @Test public void usesProviderReleaseYearWhenTitleOmitsIt() {
        assertNotEquals(VodTitleIdentityPolicy.normalize("King Kong", "1933"),
                VodTitleIdentityPolicy.normalize("King Kong", "2005"));
        assertEquals(VodTitleIdentityPolicy.normalize("King Kong (2005)", "2005"),
                VodTitleIdentityPolicy.normalize("King Kong", "2005"));
        assertEquals(VodTitleIdentityPolicy.normalize("King Kong", ""),
                VodTitleIdentityPolicy.normalize("King Kong", "unknown"));
    }

    @Test public void preservesDifferentSeasonsOfTheSameSeries() {
        assertNotEquals(VodTitleIdentityPolicy.normalize("三体（第1季）"),
                VodTitleIdentityPolicy.normalize("三体（第2季）"));
        assertEquals(VodTitleIdentityPolicy.normalize("Three Body Problem (Season 1)"),
                VodTitleIdentityPolicy.normalize("Three Body Problem (S1)"));
    }

    @Test public void removesEditionAndLanguageAnnotations() {
        assertEquals(VodTitleIdentityPolicy.normalize("Movie"),
                VodTitleIdentityPolicy.normalize("Movie (1080p)"));
        assertEquals(VodTitleIdentityPolicy.normalize("Movie"),
                VodTitleIdentityPolicy.normalize("Movie（高清）"));
        assertEquals(VodTitleIdentityPolicy.normalize("Movie"),
                VodTitleIdentityPolicy.normalize("Movie [国语中字]"));
    }

    @Test public void keepsYearButRemovesOtherTextInsideAnnotation() {
        assertEquals("movie2020", VodTitleIdentityPolicy.normalize("Movie（2020 4K 高清）"));
        assertEquals("movie1999", VodTitleIdentityPolicy.normalize("Movie (1999, Remastered)"));
    }

    @Test public void handlesMultipleAnnotationsAndNullSafely() {
        assertEquals("movie2022", VodTitleIdentityPolicy.normalize("Movie (2022) [1080p]"));
        assertEquals("", VodTitleIdentityPolicy.normalize(null));
    }

    @Test public void normalizesCaseAndPunctuation() {
        assertEquals(VodTitleIdentityPolicy.normalize("The Film"),
                VodTitleIdentityPolicy.normalize("THE-FILM"));
    }
}
