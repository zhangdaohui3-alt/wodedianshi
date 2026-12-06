package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSessionAuthorityTest {
    @Test public void liveAndReplayShareOneMonotonicTargetGeneration() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live =
                authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackSessionAuthority.Session replay =
                authority.begin(PlaybackSessionAuthority.Target.REPLAY, "replay:programme-1");

        assertTrue(replay.generation > live.generation);
        assertFalse(authority.isCurrent(live));
        assertTrue(authority.isCurrent(replay));
    }

    @Test public void beginIfCurrentAtomicallyRejectsSupersededTarget() {
        PlaybackSessionAuthority authority = new PlaybackSessionAuthority();
        PlaybackSessionAuthority.Session live =
                authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-1");
        PlaybackSessionAuthority.Session newerLive =
                authority.begin(PlaybackSessionAuthority.Target.LIVE, "live:channel-2");
        assertNull(authority.beginIfCurrent(live, PlaybackSessionAuthority.Target.REPLAY,
                "replay:programme-1"));
        assertTrue(authority.isCurrent(newerLive));
        PlaybackSessionAuthority.Session replay =
                authority.beginIfCurrent(newerLive, PlaybackSessionAuthority.Target.REPLAY,
                        "replay:programme-1");
        assertNotNull(replay);
        assertTrue(authority.isCurrent(replay));
        assertTrue(replay.generation > newerLive.generation);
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
