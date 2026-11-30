package com.wodedianshi.tv;

/**
 * Conservative gate for Media3 surface handoff.
 *
 * A PlayerView detach timeout means the playback thread did not acknowledge
 * the surface operation within its configured budget. The next engine must
 * not be admitted merely because ExoPlayer.release() subsequently returns.
 */
final class Media3SurfaceDetachPolicy {
    // One source of truth for both player construction and handoff quarantine.
    static final long DETACH_TIMEOUT_MS =
            androidx.media3.exoplayer.ExoPlayer.Builder.DEFAULT_DETACH_SURFACE_TIMEOUT_MS;

    private Media3SurfaceDetachPolicy() {}

    static boolean isUnconfirmed(long elapsedMs, long timeoutMs, boolean failed) {
        return failed || elapsedMs >= timeoutMs;
    }

    // A fallback engine is admitted only after teardown has no unresolved work.
    static boolean isFallbackBlocked(boolean releaseUnconfirmed, int pendingTeardowns) {
        return releaseUnconfirmed || pendingTeardowns > 0;
    }
}
