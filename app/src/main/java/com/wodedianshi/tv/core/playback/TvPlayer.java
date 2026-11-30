package com.wodedianshi.tv.core.playback;

import android.view.Surface;

/**
 * Engine-neutral playback boundary. Implementations own their player instance and
 * must make release idempotent. UI code depends on this contract, never on ExoPlayer
 * or LibVLC directly.
 */
public interface TvPlayer {
    enum Engine { MEDIA3, LIBVLC }
    enum State { IDLE, PREPARING, BUFFERING, READY, ENDED, FAILED, RELEASED }

    interface Listener {
        void onStateChanged(State state);
        void onError(Throwable error);
    }

    Engine engine();
    State state();
    void setListener(Listener listener);
    void setVideoSurface(Surface surface);
    void prepare(PlaybackRequest request);
    void play();
    void pause();
    void stop();
    void release();
}
