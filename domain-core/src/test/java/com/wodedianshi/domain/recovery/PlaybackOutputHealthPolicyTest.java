package com.wodedianshi.domain.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackOutputHealthPolicyTest {
    @Test public void requiresVideoPicturesToAdvance() {
        assertTrue(PlaybackOutputHealthPolicy.hasAdvancingVideoOutput(10, 11));
    }

    @Test public void rejectsFirstSampleWithoutPreviousBaseline() {
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoOutput(-1, 1));
    }

    @Test public void rejectsZeroOrRegressingVideoOutput() {
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoOutput(0, 0));
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoOutput(10, 9));
    }

    @Test public void videoHealthDoesNotRequireAnAudioTrack() {
        assertTrue(PlaybackOutputHealthPolicy.hasSustainedVideoOutput(true, true, 5000));
    }

    @Test public void stillRequiresVideoTrackFirstFrameAndSustainedProgress() {
        assertFalse(PlaybackOutputHealthPolicy.hasSustainedVideoOutput(false, true, 6000));
        assertFalse(PlaybackOutputHealthPolicy.hasSustainedVideoOutput(true, false, 6000));
        assertFalse(PlaybackOutputHealthPolicy.hasSustainedVideoOutput(true, true, 4999));
    }
}
