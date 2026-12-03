package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSessionAuthorityTest {
    @Test public void liveVodAndReplayShareOneMonotonicTargetGeneration() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live =
                authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackSessionAuthority.Session vod =
                authority.begin(PlaybackSessionAuthority.Target.VOD, "vod:movie-1");
        PlaybackSessionAuthority.Session replay =
                authority.begin(PlaybackSessionAuthority.Target.REPLAY, "replay:programme-1");

        assertTrue(vod.generation > live.generation);
        assertTrue(replay.generation > vod.generation);
        assertFalse(authority.isCurrent(live));
        assertFalse(authority.isCurrent(vod));
        assertTrue(authority.isCurrent(replay));
    }

    @Test public void invalidationRevokesEveryPreviouslyIssuedTarget() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live =
                authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackSessionAuthority.Session stopped = authority.invalidate();
        assertEquals(PlaybackSessionAuthority.Target.NONE, stopped.target);
        assertTrue(stopped.generation > live.generation);
        assertFalse(authority.isCurrent(live));
    }

    @Test public void beginIfCurrentAtomicallyRejectsSupersededTarget() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live =
                authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackSessionAuthority.Session vod =
                authority.begin(PlaybackSessionAuthority.Target.VOD, "vod:movie-1");
        assertNull(authority.beginIfCurrent(live, PlaybackSessionAuthority.Target.REPLAY,
                "replay:programme-1"));
        assertTrue(authority.isCurrent(vod));
        PlaybackSessionAuthority.Session replay =
                authority.beginIfCurrent(vod, PlaybackSessionAuthority.Target.REPLAY,
                        "replay:programme-1");
        assertNotNull(replay);
        assertTrue(authority.isCurrent(replay));
        assertTrue(replay.generation > vod.generation);
    }

    @Test public void rejectsMissingTargetOrMediaIdentity() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        try {
            authority.begin(PlaybackSessionAuthority.Target.NONE, "id");
            fail("NONE cannot own playback");
        } catch (IllegalArgumentException expected) { }
        try {
            authority.begin(PlaybackSessionAuthority.Target.REPLAY, " ");
            fail("blank media identity cannot own playback");
        } catch (IllegalArgumentException expected) { }
    }
}
