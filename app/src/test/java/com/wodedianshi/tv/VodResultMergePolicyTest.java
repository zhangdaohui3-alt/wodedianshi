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

    @Test public void httpAndHttpsChinaSourcesAreDisplayable() {
        assertTrue(VodResultMergePolicy.isDisplayableDirectCandidate("cms:film-1",
                "http://media.example.cn/movie.m3u8"));
        assertTrue(VodResultMergePolicy.isDisplayableDirectCandidate("cms:film-2",
                "HTTPS://media.example.cn/movie.mp4"));
    }

    @Test public void missingAndNonHttpUrlsAreNotDisplayable() {
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("film-1",
                "ftp://example.com/movie.mp4"));
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("film-1", ""));
    }

    @Test public void rejectsMalformedAndCredentialBearingHttpUrls() {
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("cms:1", "http://"));
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("cms:2",
                "http:///missing-host/movie.m3u8"));
        assertFalse(VodResultMergePolicy.isDisplayableDirectCandidate("cms:3",
                "http://user:pass@media.example/movie.m3u8"));
    }

    @Test public void opaqueT4EpisodeIsDisplayableOnlyWithSafeResolverTuple() {
        assertTrue(VodResultMergePolicy.isDisplayableCandidate("t4:source-1:vod-9", "",
                "https://api.example.cn/api.php/provide/vod", "线路一", "opaque-id-123"));
        assertFalse(VodResultMergePolicy.isDisplayableCandidate("t4:source-1:vod-9", "",
                "file:///tmp/parser", "线路一", "opaque-id-123"));
        assertFalse(VodResultMergePolicy.isDisplayableCandidate("cms:source-1:vod-9", "",
                "https://api.example.cn/api.php/provide/vod", "线路一", "opaque-id-123"));
        assertFalse(VodResultMergePolicy.isDisplayableCandidate("t4:source-1:vod-9", "",
                "https://api.example.cn/api.php/provide/vod", "", "opaque-id-123"));
    }

    @Test public void metadataOnlyCmsRecordIsNotMistakenForPlayableRoute() {
        assertFalse(VodResultMergePolicy.hasPlayableRoute(
                "cms:vodsrc:0123456789abcdef01234567:vod-9", "", "", "", "",
                "", ""));
    }

    @Test public void cmsEpisodeMetadataCountsAsPlayableOnlyWhenEpisodeUrlIsSafe() {
        assertTrue(VodResultMergePolicy.hasPlayableRoute(
                "cms:vodsrc:0123456789abcdef01234567:vod-9", "", "", "", "",
                "线路一", "正片$https://media.example/movie.m3u8"));
        assertFalse(VodResultMergePolicy.hasPlayableRoute(
                "cms:vodsrc:0123456789abcdef01234567:vod-9", "", "", "", "",
                "线路一", "正片$javascript:alert(1)"));
    }

    @Test public void t4ResolverTupleCountsAsPlayableRoute() {
        assertTrue(VodResultMergePolicy.hasPlayableRoute(
                "t4:source-1:vod-9", "", "https://api.example.cn/api.php/provide/vod",
                "线路一", "opaque-id-123", "", ""));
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
    @Test public void metadataOnlyCmsRecordIsSelectableForLazyDetailLookup() {
        String id = "cms:vodsrc:0123456789abcdef01234567:vod-9";
        assertTrue(VodResultMergePolicy.isDisplayableCatalogueItem(id, "流浪地球",
                "", "", "", ""));
    }

    @Test public void metadataOnlyCmsRecordRequiresStableSourceAndRecordIdentity() {
        assertFalse(VodResultMergePolicy.isDisplayableCatalogueItem("cms:source:vod-9",
                "影片", "", "", "", ""));
        assertFalse(VodResultMergePolicy.isDisplayableCatalogueItem(
                "cms:vodsrc:0123456789abcdef01234567:", "影片", "", "", "", ""));
        assertFalse(VodResultMergePolicy.isDisplayableCatalogueItem(
                "cms:vodsrc:0123456789abcdef01234567:vod-9", "", "", "", "", ""));
    }


}
