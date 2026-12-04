package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class TVBoxSourcePolicyTest {
    @Test public void firstPassSupportsOnlyCmsTypesZeroOneAndFour() {
        assertTrue(TVBoxSourcePolicy.supportsCmsType("0"));
        assertTrue(TVBoxSourcePolicy.supportsCmsType(" 1 "));
        assertTrue(TVBoxSourcePolicy.supportsCmsType("4"));
        assertFalse(TVBoxSourcePolicy.supportsCmsType("3"));
        assertFalse(TVBoxSourcePolicy.supportsCmsType("2"));
        assertFalse(TVBoxSourcePolicy.supportsCmsType("unknown"));
        assertFalse(TVBoxSourcePolicy.supportsCmsType(null));
    }

    @Test public void searchMustBeExplicitlyEnabled() {
        assertTrue(TVBoxSourcePolicy.isSearchEnabled(true));
        assertFalse(TVBoxSourcePolicy.isSearchEnabled(false));
    }

    @Test public void cmsEndpointMustBeAbsoluteHttpOrHttps() {
        assertTrue(TVBoxSourcePolicy.isHttpEndpoint("https://example.com/api.php/provide/vod"));
        assertTrue(TVBoxSourcePolicy.isHttpEndpoint("http://192.0.2.1:8080/api"));
        assertFalse(TVBoxSourcePolicy.isHttpEndpoint("ftp://example.com/api"));
        assertFalse(TVBoxSourcePolicy.isHttpEndpoint("/relative/api"));
        assertFalse(TVBoxSourcePolicy.isHttpEndpoint("https:///missing-host"));
        assertFalse(TVBoxSourcePolicy.isHttpEndpoint(null));
    }

    @Test public void playbackCandidateRejectsMetadataAndMalformedReferences() {
        assertTrue(TVBoxSourcePolicy.isPlaybackUriCandidate("https://cdn.example/video.m3u8"));
        assertTrue(TVBoxSourcePolicy.isPlaybackUriCandidate("rtsp://192.0.2.1/live"));
        assertTrue(TVBoxSourcePolicy.isPlaybackUriCandidate("file:///storage/movie.mp4"));
        assertFalse(TVBoxSourcePolicy.isPlaybackUriCandidate("meta:movie-123"));
        assertFalse(TVBoxSourcePolicy.isPlaybackUriCandidate("javascript:alert(1)"));
        assertFalse(TVBoxSourcePolicy.isPlaybackUriCandidate("data:text/plain,hello"));
        assertFalse(TVBoxSourcePolicy.isPlaybackUriCandidate("not a uri"));
        assertFalse(TVBoxSourcePolicy.isPlaybackUriCandidate("https:///missing-host"));
        assertFalse(TVBoxSourcePolicy.isPlaybackUriCandidate(""));
    }
}
