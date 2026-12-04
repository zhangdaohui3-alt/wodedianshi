package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

import java.util.HashSet;

public class BlenderOpenMovieCatalogTest {
    @Test public void curatedEntriesHaveUniqueIdsAndDirectLicensedSources() {
        HashSet<String> ids = new HashSet<>();
        assertEquals(8, BlenderOpenMovieCatalog.entries().size());
        for (BlenderOpenMovieCatalog.Entry entry : BlenderOpenMovieCatalog.entries()) {
            assertTrue(BlenderOpenMovieCatalog.isReviewedDirectSource(entry));
            assertTrue(ids.add(entry.id));
            assertTrue(entry.playbackUrl.startsWith("https://"));
            assertTrue(entry.playbackUrl.endsWith(".mp4"));
            assertFalse(entry.licenseEvidence.isEmpty());
        }
    }

    @Test public void rejectsIncompleteOrUnreviewedEntries() {
        assertFalse(BlenderOpenMovieCatalog.isReviewedDirectSource(null));
        BlenderOpenMovieCatalog.Entry invalid = new BlenderOpenMovieCatalog.Entry(
                "bad", "Bad", "https://example.com/movie.mp4", "unknown",
                "https://example.com/watch", "", 2026);
        assertFalse(BlenderOpenMovieCatalog.isReviewedDirectSource(invalid));
    }
}
