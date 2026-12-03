package com.wodedianshi.domain.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackOutputHealthPolicyTest {
    @Test public void requiresBothVideoAndAudioCountersToAdvance() {
        assertTrue(PlaybackOutputHealthPolicy.hasAdvancingVideoAndAudioOutput(10, 20, 11, 21));
    }

    @Test public void rejectsFirstSampleWithoutPreviousBaseline() {
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoAndAudioOutput(-1, -1, 1, 1));
    }

    @Test public void rejectsMissingOrZeroOutputCounters() {
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoAndAudioOutput(0, 0, 0, 1));
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoAndAudioOutput(0, 0, 1, 0));
    }

    @Test public void rejectsVideoThatAdvancesWithoutAudioBuffers() {
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoAndAudioOutput(10, 20, 11, 20));
    }

    @Test public void rejectsAudioThatAdvancesWithoutVideoPictures() {
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoAndAudioOutput(10, 20, 10, 21));
    }

    @Test public void rejectsCounterRegression() {
        assertFalse(PlaybackOutputHealthPolicy.hasAdvancingVideoAndAudioOutput(10, 20, 9, 21));
    }
}
