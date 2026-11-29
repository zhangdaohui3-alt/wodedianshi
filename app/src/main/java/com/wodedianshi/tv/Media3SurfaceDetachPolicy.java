package com.wodedianshi.tv;

/**
 * Conservative gate for Media3 surface handoff.
 *
 * A PlayerView detach timeout means the playback thread did not acknowledge
 * the surface operation within its configured budget. The next engine must
 * not be admitted merely because ExoPlayer.release() subsequently returns.
 */
final class Media3SurfaceDetachPolicy {
    private Media3SurfaceDetachPolicy() {}

    static boolean isUnconfirmed(long elapsedMs, long timeoutMs, boolean failed) {
        return failed || elapsedMs >= timeoutMs;
    }
}
