package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSessionPolicyTest {
    private final Object activePlayer = new Object();
    private final Object retiredPlayer = new Object();

    @Test public void acceptsOnlyCurrentLiveSession() {
        assertTrue(PlaybackSessionPolicy.isCurrent(
                activePlayer, activePlayer, "42:7:1", "42:7:1", true, true));
    }

    @Test public void rejectsCallbackFromRetiredPlayer() {
        assertFalse(PlaybackSessionPolicy.isCurrent(
                retiredPlayer, activePlayer, "42:7:1", "42:7:1", true, true));
    }

    @Test public void rejectsMediaItemFromDifferentTune() {
        assertFalse(PlaybackSessionPolicy.isCurrent(
                activePlayer, activePlayer, "43:7:1", "42:7:1", true, true));
    }

    @Test public void rejectsMissingOrEmptyMediaIdentity() {
        assertFalse(PlaybackSessionPolicy.isCurrent(
                activePlayer, activePlayer, "", "", true, true));
        assertFalse(PlaybackSessionPolicy.isCurrent(
                activePlayer, activePlayer, null, "42:7:1", true, true));
        assertFalse(PlaybackSessionPolicy.isCurrent(
                activePlayer, activePlayer, "42:7:1", null, true, true));
    }

    @Test public void rejectsVodAndStoppedActivityCallbacks() {
        assertFalse(PlaybackSessionPolicy.isCurrent(
                activePlayer, activePlayer, "42:7:1", "42:7:1", false, true));
        assertFalse(PlaybackSessionPolicy.isCurrent(
                activePlayer, activePlayer, "42:7:1", "42:7:1", true, false));
    }

    @Test public void rejectsNullOwnerEvenWhenBothOwnersAreNull() {
        assertFalse(PlaybackSessionPolicy.isCurrent(
                null, null, "42:7:1", "42:7:1", true, true));
    }
}
