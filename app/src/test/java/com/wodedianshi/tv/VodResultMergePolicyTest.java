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

    @Test public void httpAndMissingUrlsAreNotDisplayable() {
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("film-1",
                "http://example.com/movie.mp4"));
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("film-1", ""));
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
