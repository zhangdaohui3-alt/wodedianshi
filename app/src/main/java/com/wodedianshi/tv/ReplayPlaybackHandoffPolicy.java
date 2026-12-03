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
                // A replay must be returnable to the exact original live route.
                // Never consume the decoder when the origin snapshot is incomplete.
                && request.hasRestorableOrigin()
                && request.belongsTo(currentLiveSession)
                && request.originLiveSession.equals(currentLiveSession)
                && liveReleaseConfirmed
                && decoderAvailable
                && activityStarted
                && !playbackLocked;
    }

    /**
     * Stronger admission overload for the application runtime. In addition to
     * the engine health key, require the single cross-domain authority to still
     * own the exact LIVE target. This prevents a late resolver result from
     * handing off after VOD, replay, or a newer live tune superseded it.
     */
    public static boolean mayStart(ReplayPlaybackRequest request,
            PlaybackSessionAuthority authority, PlaybackSessionAuthority.Session liveTarget,
            PlaybackHealthGate.SessionKey currentLiveSession,
            boolean liveReleaseConfirmed, boolean decoderAvailable,
            boolean activityStarted, boolean playbackLocked) {
        return authority != null && liveTarget != null
                && liveTarget.target == PlaybackSessionAuthority.Target.LIVE
                && currentLiveSession != null
                && liveTarget.mediaId.equals(currentLiveSession.mediaId)
                && authority.isCurrent(liveTarget)
                && mayStart(request, currentLiveSession, liveReleaseConfirmed,
                        decoderAvailable, activityStarted, playbackLocked);
    }

    /**
     * Publish the REPLAY owner only if the captured LIVE target still owns
     * playback after the caller's engine-release barrier has confirmed release.
     * Returns null when a newer playback intent superseded the request.
     */
    public static PlaybackSessionAuthority.Session beginReplayTarget(
            ReplayPlaybackRequest request, PlaybackSessionAuthority authority,
            PlaybackSessionAuthority.Session capturedLiveTarget,
            PlaybackHealthGate.SessionKey currentLiveSession,
            boolean liveReleaseConfirmed, boolean decoderAvailable,
            boolean activityStarted, boolean playbackLocked) {
        if (!mayStart(request, authority, capturedLiveTarget, currentLiveSession,
                liveReleaseConfirmed, decoderAvailable, activityStarted, playbackLocked)) return null;
        return authority.beginIfCurrent(capturedLiveTarget,
                PlaybackSessionAuthority.Target.REPLAY, request.mediaId);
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

    /**
     * Runtime-safe restore admission: the same top-level authority must still
     * own this exact REPLAY target as well as the matching engine health key.
     */
    public static boolean mayRestore(ReplayPlaybackRequest request,
            PlaybackSessionAuthority authority, PlaybackSessionAuthority.Session replayTarget,
            PlaybackHealthGate.SessionKey currentSession,
            PlaybackHealthGate.SessionKey replaySession,
            boolean replayReleaseConfirmed, String currentChannelKey,
            String currentSourceKey, boolean activityStarted, boolean playbackLocked) {
        return authority != null && replayTarget != null
                && replayTarget.target == PlaybackSessionAuthority.Target.REPLAY
                && currentSession != null
                && replayTarget.mediaId.equals(currentSession.mediaId)
                && authority.isCurrent(replayTarget)
                && mayRestore(request, currentSession, replaySession,
                        replayReleaseConfirmed, currentChannelKey, currentSourceKey,
                        activityStarted, playbackLocked);
    }
}
