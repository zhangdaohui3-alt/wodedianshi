package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaylistSourceIdentityPolicyTest {
    @Test public void onlyNonemptyNonambiguousIdsAreUsable() {
        assertTrue(PlaylistSourceIdentityPolicy.isUsable("builtin.cn.cctv"));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable(""));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable("  "));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable(null));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable(
                PlaylistSourceIdentityPolicy.AMBIGUOUS_ID));
    }

    @Test public void discoveryFingerprintChangesWhenOnlyFeedIdentityChanges() {
        SourceUpdateWorker.Entry first = new SourceUpdateWorker.Entry(
                "CCTV-1", "https://example.invalid/live.m3u8", "News", false,
                "china", "cctv1", "CCTV-1", "", "", "", "feed.alpha");
        SourceUpdateWorker.Entry second = new SourceUpdateWorker.Entry(
                "CCTV-1", "https://example.invalid/live.m3u8", "News", false,
                "china", "cctv1", "CCTV-1", "", "", "", "feed.beta");

        assertNotEquals(
                SourceUpdateWorker.discoveryFingerprint(java.util.Collections.singletonList(first)),
                SourceUpdateWorker.discoveryFingerprint(java.util.Collections.singletonList(second)));
    }
    @Test public void customPlaylistIdentityIsStableAndDoesNotExposeOrigin() {
        String origin = "https://playlist.example/list.m3u?token=private";
        String first = PlaylistSourceIdentityPolicy.customId(origin);
        assertEquals(first, PlaylistSourceIdentityPolicy.customId(origin));
        assertNotEquals(first, PlaylistSourceIdentityPolicy.customId("https://other.example/list.m3u"));
        assertTrue(first.startsWith("custom."));
        assertFalse(first.contains("private"));
        assertEquals("", PlaylistSourceIdentityPolicy.customId(" "));
        assertTrue(PlaylistSourceIdentityPolicy.isUsable(first));
    }

}
