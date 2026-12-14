package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodCmsEpisodeIdentityPolicyTest {
    private static final String ITEM = "cms:vodsrc:0123456789abcdef01234567:501";

    @Test public void sameEpisodeKeepsIdentityWhenProviderOrderChanges() {
        assertEquals(VodCmsEpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集"),
                VodCmsEpisodeIdentityPolicy.buildIdentifier(ITEM, " 第 1 集 "));
    }

    @Test public void differentEpisodesDoNotShareWatchHistory() {
        assertNotEquals(VodCmsEpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集"),
                VodCmsEpisodeIdentityPolicy.buildIdentifier(ITEM, "第2集"));
    }

    @Test public void retryDoesNotNestEpisodeIdentity() {
        String first = VodCmsEpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集");
        assertEquals(first, VodCmsEpisodeIdentityPolicy.buildIdentifier(first, "第1集"));
    }

    @Test public void retainsProviderAndSourceIdentity() {
        String id = VodCmsEpisodeIdentityPolicy.buildIdentifier(ITEM, "第1集");
        assertTrue(id.startsWith(ITEM + "|episode|"));
        assertEquals("vodsrc:0123456789abcdef01234567",
                VodSourceIdentityPolicy.sourceIdFromIdentifier(id));
    }

    @Test public void rejectsMissingEpisodeName() {
        assertEquals("", VodCmsEpisodeIdentityPolicy.buildIdentifier(ITEM, " "));
    }
}
