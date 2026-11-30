package com.wodedianshi.tv.core.playback.libvlc;

import org.videolan.libvlc.MediaPlayer;

import com.wodedianshi.tv.core.playback.TvPlayer;

/** Maps LibVLC's asynchronous events onto the engine-neutral playback states. */
final class LibVlcEventStateMapper {
    private LibVlcEventStateMapper() {}

    static TvPlayer.State map(int eventType) {
        switch (eventType) {
            case MediaPlayer.Event.Opening:
                return TvPlayer.State.PREPARING;
            case MediaPlayer.Event.Buffering:
                return TvPlayer.State.BUFFERING;
            case MediaPlayer.Event.Playing:
            case MediaPlayer.Event.Paused:
                return TvPlayer.State.READY;
            case MediaPlayer.Event.Stopped:
                return TvPlayer.State.IDLE;
            case MediaPlayer.Event.EndReached:
                return TvPlayer.State.ENDED;
            case MediaPlayer.Event.EncounteredError:
                return TvPlayer.State.FAILED;
            default:
                return null;
        }
    }
}
