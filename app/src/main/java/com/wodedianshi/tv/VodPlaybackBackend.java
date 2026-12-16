package com.wodedianshi.tv;

/**
 * Small transport contract shared by independent VOD playback engines.
 * All timeline values are milliseconds; zero duration means not seekable.
 */
public interface VodPlaybackBackend {
    interface Listener {
        void onReady();
        default void onBuffering(float percent) { }
        void onVideoOutput(boolean available);
        default void onAudioTrackState(int trackCount, int selectedTrackId) { }
        /** Reports an in-place decoder recovery without treating it as a route failure. */
        default void onDecoderFallback(String detail) { }
        void onFailure(String reason);
        void onEnded();
    }

    void setListener(Listener listener);
    void play(String url);
    void pause();
    void resume();
    boolean isPlaying();
    long getPositionMs();
    long getDurationMs();
    /** Native output counters; null means the backend cannot prove rendered output. */
    default long[] getOutputCounters() { return null; }
    boolean seekToMs(long positionMs);
    default void setVideoScaleMode(int mode) { }
    void release();
}
