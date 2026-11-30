package com.wodedianshi.tv.core.playback.libvlc;

import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.view.Surface;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;

import com.wodedianshi.tv.core.playback.PlaybackRequest;
import com.wodedianshi.tv.core.playback.TvPlayer;

import java.util.ArrayList;
import java.util.Objects;

/**
 * LibVLC implementation of the engine-neutral player contract.
 *
 * All public operations and Surface changes are main-thread confined because
 * LibVLC's Android video-output API is main-thread oriented. The adapter owns
 * both LibVLC and MediaPlayer and releases them together.
 */
public final class LibVlcTvPlayer implements TvPlayer {
    private final LibVLC libVlc;
    private final MediaPlayer player;
    private volatile State state = State.IDLE;
    private volatile Listener listener;
    private volatile boolean released;
    private long session;
    private Surface videoSurface;

    public LibVlcTvPlayer(Context context) {
        Objects.requireNonNull(context, "context");
        ArrayList<String> options = new ArrayList<>();
        options.add("--no-video-title-show");
        libVlc = new LibVLC(context.getApplicationContext(), options);
        player = new MediaPlayer(libVlc);
        player.setVideoTitleDisplay(MediaPlayer.Position.Disable, 0);
    }

    @Override public Engine engine() { return Engine.LIBVLC; }
    @Override public State state() { return state; }

    @Override public void setListener(Listener listener) {
        checkMainThread();
        ensureNotReleased();
        this.listener = listener;
        if (listener != null) listener.onStateChanged(state);
    }

    @Override public void setVideoSurface(Surface surface) {
        checkMainThread();
        ensureNotReleased();
        if (surface != null && !surface.isValid()) {
            throw new IllegalArgumentException("Video surface is not valid");
        }
        if (videoSurface == surface) return;

        if (player.getVLCVout().areViewsAttached()) {
            player.getVLCVout().detachViews();
        }
        videoSurface = surface;
        if (surface != null) {
            player.getVLCVout().setVideoSurface(surface, null);
            player.getVLCVout().attachViews();
        }
    }

    @Override public void prepare(PlaybackRequest request) {
        checkMainThread();
        ensureNotReleased();
        Objects.requireNonNull(request, "request");

        final long thisSession = ++session;
        // Replace the listener for each media session. A late callback delivered
        // through an older listener cannot mutate the state of the new session.
        player.setEventListener(null);
        player.setEventListener(new MediaPlayer.EventListener() {
            @Override public void onEvent(MediaPlayer.Event event) {
                if (event == null) return;
                State next = LibVlcEventStateMapper.map(event.type);
                if (next == null || released || thisSession != session) return;
                publish(next);
                if (next == State.FAILED) {
                    Listener current = listener;
                    if (current != null) {
                        current.onError(new IllegalStateException(
                                "LibVLC encountered a playback error for source "
                                        + request.source().id()));
                    }
                }
            }
        });

        Media media = new Media(libVlc, Uri.parse(request.source().uri().toString()));
        try {
            media.addOption(":network-caching=1000");
            player.setMedia(media);
        } finally {
            media.release();
        }
        publish(State.PREPARING);
    }

    @Override public void play() {
        checkMainThread();
        ensureNotReleased();
        if (!player.hasMedia()) throw new IllegalStateException("No media has been prepared");
        player.play();
    }

    @Override public void pause() {
        checkMainThread();
        ensureNotReleased();
        if (player.hasMedia()) player.pause();
    }

    @Override public void stop() {
        checkMainThread();
        ensureNotReleased();
        ++session;
        player.setEventListener(null);
        if (player.hasMedia()) player.stop();
        publish(State.IDLE);
    }

    @Override public void release() {
        checkMainThread();
        if (released) return;
        released = true;
        ++session;
        player.setEventListener(null);
        if (player.getVLCVout().areViewsAttached()) {
            player.getVLCVout().detachViews();
        }
        videoSurface = null;
        player.release();
        libVlc.release();
        publish(State.RELEASED);
        listener = null;
    }

    private void publish(State next) {
        if (released && next != State.RELEASED) return;
        state = next;
        Listener current = listener;
        if (current != null) current.onStateChanged(next);
    }

    private void ensureNotReleased() {
        if (released) throw new IllegalStateException("LibVLC player has been released");
    }

    private static void checkMainThread() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            throw new IllegalStateException("LibVLC player operations must run on the main thread");
        }
    }
}
