package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.*;

public class VodT4EpisodeIdentityPolicyTest {
    private static final String ITEM = "t4:vodsrc:0123456789abcdef01234567:video-9";

    @Test public void differentEpisodesHaveDifferentHistoryIds() {
        assertNotEquals(VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集"),
                VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第2集"));
    }

    @Test public void sameEpisodeUsesSameIdAcrossDifferentRoutesAndWhitespace() {
        String first = VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第 01 集");
        String second = VodT4EpisodeIdentityPolicy.buildIdentifier(
                ITEM + "|t4episode|old-route", "第01集");
        assertEquals(first, second);
    }

    @Test public void routeFallbackDoesNotNestEpisodeIdentity() {
        String first = VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集");
        String retried = VodT4EpisodeIdentityPolicy.buildIdentifier(first, "第1集");
        assertEquals(first, retried);
    }

    @Test public void retainsProviderAndSourceIdentity() {
        String id = VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集");
        assertTrue(id.startsWith(ITEM + "|t4episode|"));
        assertEquals("vodsrc:0123456789abcdef01234567",
                VodSourceIdentityPolicy.sourceIdFromIdentifier(id));
    }

    @Test public void normalizesZeroPaddingAndFullWidthPunctuationLikeOtherProviders() {
        assertEquals(VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第001集"),
                VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集"));
        assertEquals(VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第01集（上）"),
                VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集(上)"));
    }

    @Test public void differentEpisodeNumbersRemainDistinctAfterNormalization() {
        assertNotEquals(VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第10集"),
                VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集"));
    }

    @Test public void rejectsMissingEpisodeIdentity() {
        assertEquals("", VodT4EpisodeIdentityPolicy.buildIdentifier(ITEM, "  "));
    }
}
