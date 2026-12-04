package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodListingEligibilityPolicyTest {
    @Test public void acceptsDirectHttpsPlaybackCandidates() {
        assertTrue(VodListingEligibilityPolicy.isDisplayCandidate(
                "cctv:episode-1", "https://example.org/video.m3u8"));
        assertTrue(VodListingEligibilityPolicy.isDisplayCandidate(
                "commons:file-1", "https://upload.wikimedia.org/video.mp4"));
    }

    @Test public void rejectsMetadataOnlyCards() {
        assertFalse(VodListingEligibilityPolicy.isDisplayCandidate(
                "meta:apple-123", ""));
        assertFalse(VodListingEligibilityPolicy.isDisplayCandidate(
                "meta:wiki-123", "https://en.wikipedia.org/wiki/Film"));
    }

    @Test public void rejectsRetiredLibraryOfCongressEntries() {
        assertFalse(VodListingEligibilityPolicy.isDisplayCandidate(
                "loc:loc-item-1", "https://loc.gov/video.mp4"));
    }

    @Test public void rejectsMissingOrUnsafePlaybackUrls() {
        assertFalse(VodListingEligibilityPolicy.isDisplayCandidate("movie-1", null));
        assertFalse(VodListingEligibilityPolicy.isDisplayCandidate("movie-1", "http://example.org/a.mp4"));
        assertFalse(VodListingEligibilityPolicy.isDisplayCandidate("movie-1", "not-a-url"));
        assertFalse(VodListingEligibilityPolicy.isDisplayCandidate("", "https://example.org/a.mp4"));
    }
}
