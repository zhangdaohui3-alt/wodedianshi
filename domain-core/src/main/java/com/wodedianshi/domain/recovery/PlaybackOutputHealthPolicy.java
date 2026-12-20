package com.wodedianshi.domain.recovery;

/**
 * Playback health gate for VOD. Video progress is the playback requirement;
 * audio-track availability is diagnostic and must not block silent/video-only media.
 */
public final class PlaybackOutputHealthPolicy {
    private PlaybackOutputHealthPolicy() { }

    public static boolean hasAdvancingVideoOutput(long previousPictures, long currentPictures) {
        return previousPictures >= 0L && currentPictures > previousPictures;
    }

    public static boolean hasSustainedVideoOutput(boolean hasVideoTrack,
            boolean renderedFirstFrame, long sustainedProgressMs) {
        return hasVideoTrack && renderedFirstFrame && sustainedProgressMs >= 5000L;
    }
}
