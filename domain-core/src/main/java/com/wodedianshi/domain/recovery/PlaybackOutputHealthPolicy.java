package com.wodedianshi.domain.recovery;

/**
 * Conservative proof gate for a video playback recovery.
 * Both decoded video pictures and played audio buffers must be non-zero and
 * advance between native samples. This does not prove sound reached speakers.
 */
public final class PlaybackOutputHealthPolicy {
    private PlaybackOutputHealthPolicy() { }

    public static boolean hasAdvancingVideoAndAudioOutput(
            long previousPictures, long previousAudioBuffers,
            long currentPictures, long currentAudioBuffers) {
        return previousPictures >= 0L && previousAudioBuffers >= 0L
                && currentPictures > previousPictures
                && currentAudioBuffers > previousAudioBuffers;
    }
}
