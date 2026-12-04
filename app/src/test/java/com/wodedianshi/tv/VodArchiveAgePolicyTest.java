package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodArchiveAgePolicyTest {
    @Test public void filtersDatedPre1980ArchiveItemsFromDefaultShelves() {
        assertTrue(VodArchiveAgePolicy.isLegacyForDefaultShelf("1937-01-01", false));
        assertTrue(VodArchiveAgePolicy.isLegacyForDefaultShelf("Release 1968", false));
    }

    @Test public void preservesModernAndUndatedRecords() {
        assertFalse(VodArchiveAgePolicy.isLegacyForDefaultShelf("1980", false));
        assertFalse(VodArchiveAgePolicy.isLegacyForDefaultShelf("2024-05-01", false));
        assertFalse(VodArchiveAgePolicy.isLegacyForDefaultShelf("", false));
        assertFalse(VodArchiveAgePolicy.isLegacyForDefaultShelf(null, false));
    }

    @Test public void explicitTitleSearchCanStillFindOlderFilms() {
        assertFalse(VodArchiveAgePolicy.isLegacyForDefaultShelf("1937", true));
    }
}
