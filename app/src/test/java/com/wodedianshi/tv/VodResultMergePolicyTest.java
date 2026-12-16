package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodResultMergePolicyTest {
    @Test public void metadataOnlyRecordIsNotDisplayable() {
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("meta:film-1", ""));
    }

    @Test public void directHttpsMediaCandidateIsDisplayable() {
        assertTrue(VodResultMergePolicy.isDisplayableDirectCandidate("archive:film-1",
                "https://archive.org/download/film/video.mp4"));
    }

    @Test public void publicHttpMediaCandidateIsDisplayable() {
        assertTrue(VodResultMergePolicy.isDisplayableDirectCandidate("film-1",
                "http://example.com/movie.mp4"));
    }

    @Test public void rtspMediaCandidateIsDisplayable() {
        assertTrue(VodResultMergePolicy.isDisplayableDirectCandidate("film-1",
                "rtsp://example.com/movie"));
    }

    @Test public void metadataIdentifierWithResolvedMediaUrlIsDisplayable() {
        assertTrue(VodResultMergePolicy.isDisplayableDirectCandidate("meta:film-1",
                "https://cdn.example.com/movie.m3u8"));
    }

    @Test public void unsafeOrMissingUrlsAreNotDisplayable() {
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("film-1", ""));
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("film-1",
                "file:///sdcard/movie.mp4"));
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("film-1",
                "https://user:pass@example.com/movie.mp4"));
    }

    @Test public void playableResultReplacesMetadataOnlyResult() {
        assertTrue(VodResultMergePolicy.shouldReplace(false, true));
    }

    @Test public void metadataCannotReplacePlayableResult() {
        assertFalse(VodResultMergePolicy.shouldReplace(true, false));
    }

    @Test public void duplicateMetadataDoesNotReplaceMetadata() {
        assertFalse(VodResultMergePolicy.shouldReplace(false, false));
    }

    @Test public void laterPlayableDuplicateDoesNotReplaceExistingPlayable() {
        assertFalse(VodResultMergePolicy.shouldReplace(true, true));
    }
}
