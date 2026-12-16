package com.wodedianshi.tv;

/**
 * Small transport contract shared by independent VOD playback engines.
 * All timeline values are milliseconds; zero duration means not seekable.
 */
public interface VodPlaybackBackend {
    interface Listener {
        void onReady();
        void onVideoOutput(boolean available);
        default void onAudioTrackState(int trackCount, int selectedTrackId) { }
        void onFailure(String reason);
        void onEnded();
    }

    void setListener(Listener listener);
    void play(String url);
    /** Per-title request headers; backends may support a documented subset. */
    default void play(String url, java.util.Map<String, String> requestHeaders) {
        play(url);
    }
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
