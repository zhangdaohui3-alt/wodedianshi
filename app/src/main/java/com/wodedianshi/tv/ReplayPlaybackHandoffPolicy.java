package com.wodedianshi.tv;

import com.wodedianshi.tv.resilience.PlaybackHealthGate;

/**
 * Pure admission policy for replay handoff through MainActivity's existing
 * decoder owner. It owns no player, session, callback, thread, or UI state.
 *
 * Callers must still perform the actual release/start/restore operations and
 * pass evidence from their existing release barriers and lifecycle owner.
 */
public final class ReplayPlaybackHandoffPolicy {
    private ReplayPlaybackHandoffPolicy() {}

    /**
     * A replay target may start only after the exact originating live session
     * is still authoritative and its engine release has been confirmed.
     */
    public static boolean mayStart(ReplayPlaybackRequest request,
            PlaybackHealthGate.SessionKey currentLiveSession,
            boolean liveReleaseConfirmed, boolean decoderAvailable,
            boolean activityStarted, boolean playbackLocked) {
        return request != null
                && request.belongsTo(currentLiveSession)
                && request.originLiveSession.equals(currentLiveSession)
                && liveReleaseConfirmed
                && decoderAvailable
                && activityStarted
                && !playbackLocked;
    }

    /**
     * Restoring live is permitted only for the replay session that actually
     * consumed this request, after its decoder release is confirmed. A newer
     * session, lock, stopped Activity, or unavailable original route cancels
     * restoration rather than reviving stale playback.
     */
    public static boolean mayRestore(ReplayPlaybackRequest request,
            PlaybackHealthGate.SessionKey currentSession,
            PlaybackHealthGate.SessionKey replaySession,
            boolean replayReleaseConfirmed, String currentChannelKey,
            String currentSourceKey, boolean activityStarted, boolean playbackLocked) {
        return request != null
                && currentSession != null
                && replaySession != null
                && currentSession.equals(replaySession)
                && replaySession.generation > request.originLiveSession.generation
                && replaySession.mediaId.equals(request.mediaId)
                && replayReleaseConfirmed
                && request.hasRestorableOrigin()
                && request.originChannelKey.equals(currentChannelKey == null ? "" : currentChannelKey.trim())
                && request.originSourceKey.equals(currentSourceKey == null ? "" : currentSourceKey.trim())
                && activityStarted
                && !playbackLocked;
    }
}
