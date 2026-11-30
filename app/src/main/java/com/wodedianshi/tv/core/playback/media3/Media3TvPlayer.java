package com.wodedianshi.tv.core.playback.media3;

import android.view.Surface;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

import com.wodedianshi.tv.core.playback.PlaybackRequest;
import com.wodedianshi.tv.core.playback.TvPlayer;

import java.util.Objects;

/**
 * Media3 implementation of the engine-neutral TV player contract.
 * The ExoPlayer instance is transferred to this adapter and released with it.
 */
public final class Media3TvPlayer implements TvPlayer {
    private final ExoPlayer player;
    private volatile State state = State.IDLE;
    private volatile Listener listener;
    private boolean released;

    private final Player.Listener playerListener = new Player.Listener() {
        @Override public void onPlaybackStateChanged(int playbackState) {
            switch (playbackState) {
                case Player.STATE_BUFFERING:
                    publish(State.BUFFERING);
                    break;
                case Player.STATE_READY:
                    publish(State.READY);
                    break;
                case Player.STATE_ENDED:
                    publish(State.ENDED);
                    break;
                case Player.STATE_IDLE:
                default:
                    if (!released) publish(State.IDLE);
                    break;
            }
        }

        @Override public void onPlayerError(PlaybackException error) {
            publish(State.FAILED);
            Listener current = listener;
            if (current != null) current.onError(error);
        }
    };

    public Media3TvPlayer(ExoPlayer player) {
        this.player = Objects.requireNonNull(player, "player");
        this.player.addListener(playerListener);
    }

    @Override public Engine engine() { return Engine.MEDIA3; }
    @Override public State state() { return state; }

    @Override public void setListener(Listener listener) {
        this.listener = listener;
        if (listener != null) listener.onStateChanged(state);
    }

    @Override public void setVideoSurface(Surface surface) {
        ensureNotReleased();
        if (surface == null) player.clearVideoSurface();
        else player.setVideoSurface(surface);
    }

    @Override public void prepare(PlaybackRequest request) {
        ensureNotReleased();
        Objects.requireNonNull(request, "request");
        MediaItem.Builder item = new MediaItem.Builder()
                .setUri(request.source().uri().toString());
        if (!request.mediaId().isEmpty()) item.setMediaId(request.mediaId());
        publish(State.PREPARING);
        player.setMediaItem(item.build());
        player.prepare();
    }

    @Override public void play() {
        ensureNotReleased();
        player.play();
    }

    @Override public void pause() {
        ensureNotReleased();
        player.pause();
    }

    @Override public void stop() {
        ensureNotReleased();
        player.stop();
        publish(State.IDLE);
    }

    @Override public void release() {
        if (released) return;
        released = true;
        player.removeListener(playerListener);
        player.release();
        publish(State.RELEASED);
        listener = null;
    }

    private void ensureNotReleased() {
        if (released) throw new IllegalStateException("Media3 player has been released");
    }

    private void publish(State next) {
        state = next;
        Listener current = listener;
        if (current != null) current.onStateChanged(next);
    }
}
