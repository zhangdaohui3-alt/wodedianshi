package com.wodedianshi.tv;

/**
 * Single cross-domain playback target authority.
 *
 * Engine-specific generations (for example VOD Media3 -> LibVLC fallback)
 * remain local sub-session guards. This token identifies which top-level
 * playback target currently owns the user's playback intent.
 */
public final class PlaybackSessionAuthority {
    public enum Target { NONE, LIVE, VOD, REPLAY }

    public static final class Session {
        public final long generation;
        public final Target target;
        public final String mediaId;

        private Session(long generation, Target target, String mediaId) {
            this.generation = generation;
            this.target = target;
            this.mediaId = mediaId;
        }
    }

    private long generation;
    private Session current = new Session(0L, Target.NONE, "");

    public synchronized Session begin(Target target, String mediaId) {
        if (target == null || target == Target.NONE) {
            throw new IllegalArgumentException("A playback target is required");
        }
        String id = mediaId == null ? "" : mediaId.trim();
        if (id.isEmpty()) throw new IllegalArgumentException("A media identity is required");
        current = new Session(++generation, target, id);
        return current;
    }

    /**
     * Atomically replaces an exact current target. This closes the race between
     * checking the LIVE owner and publishing a REPLAY owner after async release.
     * A stale resolver/release callback cannot replace a newer user's target.
     */
    public synchronized Session beginIfCurrent(Session expected, Target target, String mediaId) {
        if (!isCurrent(expected)) return null;
        return begin(target, mediaId);
    }

    public synchronized Session invalidate() {
        current = new Session(++generation, Target.NONE, "");
        return current;
    }

    public synchronized boolean isCurrent(Session session) {
        return session != null && current.generation == session.generation
                && current.target == session.target && current.mediaId.equals(session.mediaId);
    }

    public synchronized Session current() {
        return current;
    }
}
