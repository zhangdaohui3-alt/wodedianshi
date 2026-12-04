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
     * Zero/unknown audio-track metadata is provisional during native media
     * parsing. Permit two bounded rechecks; unknown remains audio-required
     * after the limit, while three confirmed zero-track samples may be video-only.
     */
    public static boolean shouldRetryReplayAudioTrackInspection(
            int trackCount, int completedChecks) {
        return trackCount <= 0 && completedChecks < 3;
    }

    /** A fresh, known LibVLC audio-buffer count is required for each health sample. */
    public static boolean hasAudioBufferAdvanced(long previousCount, long currentCount) {
        return previousCount >= 0L && currentCount > previousCount;
    }

    /** Admit a queued LIVE tune only while its exact user intent is still current. */
    public static boolean mayRunPendingLiveTune(long expectedTune, long currentTune,
            int expectedChannel, int currentChannel, String expectedSourceKey,
            String currentSourceKey, boolean activityStarted, boolean finishing,
            boolean destroyed, boolean vodPanelActive, boolean decoderReleaseUnconfirmed) {
        return expectedTune == currentTune
                && expectedChannel == currentChannel
                && expectedSourceKey != null && !expectedSourceKey.isEmpty()
                && expectedSourceKey.equals(currentSourceKey)
                && activityStarted && !finishing && !destroyed
                && !vodPanelActive && !decoderReleaseUnconfirmed;
    }

    /**
     * A cancelled pre-start handoff may resume the latest LIVE selection only
     * after both engines are released and the original LIVE authority remains current.
     */
    public static boolean mayResumeLiveAfterCancelledHandoff(
            PlaybackSessionAuthority authority,
            PlaybackSessionAuthority.Session originTarget,
            PlaybackSessionAuthority.Session currentTarget,
            PlaybackHealthGate.SessionKey originHealth,
            PlaybackHealthGate.SessionKey currentHealth,
            PlaybackReleaseBarrier releaseBarrier, boolean decoderAvailable,
            boolean activityStarted, boolean finishing, boolean destroyed,
            boolean playbackLocked) {
        return authority != null && originTarget != null
                && originTarget == currentTarget
                && originTarget.target == PlaybackSessionAuthority.Target.LIVE
                && authority.isCurrent(originTarget)
                && originHealth != null && originHealth.equals(currentHealth)
                && originHealth.generation == originTarget.generation
                && originHealth.mediaId.equals(originTarget.mediaId)
                && releaseBarrier != null
                && releaseBarrier.state() == PlaybackReleaseBarrier.State.RELEASED
                && decoderAvailable && activityStarted && !finishing && !destroyed
                && !playbackLocked;
    }

    /** Admit exactly one finish operation for the currently owned replay target. */
    public static boolean mayBeginFinish(ReplayPlaybackRequest request,
            PlaybackSessionAuthority.Session activeTarget, boolean alreadyFinishing) {
        return !alreadyFinishing
                && request != null
                && activeTarget != null
                && activeTarget.target == PlaybackSessionAuthority.Target.REPLAY
                && activeTarget.mediaId.equals(request.mediaId);
    }

    /**
     * Backgrounding an in-flight replay records an intent to resume the
     * originating LIVE channel on the next foreground lifecycle. It must
     * never preserve the REPLAY target itself across Activity teardown.
     */
    public static boolean shouldResumeLiveAfterBackground(boolean hasActiveReplayRequest,
            PlaybackSessionAuthority.Session activePlaybackSession) {
        return hasActiveReplayRequest
                || (activePlaybackSession != null
                && activePlaybackSession.target == PlaybackSessionAuthority.Target.REPLAY);
    }

    /**
     * Validate a delayed replay-release continuation against every captured owner
     * before it is allowed to mutate playback state. Request and authority-session
     * identity are intentionally reference-based; health identity is value-based.
     */
    public static boolean isCurrentReleaseContinuation(long expectedHandoff,
            long currentHandoff, ReplayPlaybackRequest expectedRequest,
            ReplayPlaybackRequest currentRequest,
            PlaybackSessionAuthority.Session expectedReplayTarget,
            PlaybackSessionAuthority.Session currentPlaybackTarget,
            PlaybackSessionAuthority authority,
            PlaybackHealthGate.SessionKey expectedHealth,
            PlaybackHealthGate.SessionKey currentHealth) {
        return expectedHandoff == currentHandoff
                && expectedRequest != null
                && expectedRequest == currentRequest
                && expectedReplayTarget != null
                && expectedReplayTarget == currentPlaybackTarget
                && expectedReplayTarget.target == PlaybackSessionAuthority.Target.REPLAY
                && expectedReplayTarget.mediaId.equals(expectedRequest.mediaId)
                && authority != null
                && authority.isCurrent(expectedReplayTarget)
                && expectedHealth != null
                // The health key must describe this exact REPLAY authority generation,
                // not merely remain unchanged between callback capture and execution.
                && expectedHealth.generation == expectedReplayTarget.generation
                && expectedHealth.mediaId.equals(expectedRequest.mediaId)
                && expectedHealth.equals(currentHealth);
    }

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
     * Require both authorities to identify the same generation, not merely
     * the same media ID. Media IDs can be reused by a later tune/session.
     */
    public static boolean mayStart(ReplayPlaybackRequest request,
            PlaybackSessionAuthority authority, PlaybackSessionAuthority.Session liveTarget,
            PlaybackHealthGate.SessionKey currentLiveSession,
            boolean liveReleaseConfirmed, boolean decoderAvailable,
            boolean activityStarted, boolean playbackLocked) {
        return authority != null && liveTarget != null
                && liveTarget.target == PlaybackSessionAuthority.Target.LIVE
                && currentLiveSession != null
                && liveTarget.generation == currentLiveSession.generation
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
     * Barrier-aware admission. A caller cannot turn a boolean or a partial
     * teardown callback into release proof: every registered engine must have
     * completed and the one-shot barrier must be terminal RELEASED.
     */
    public static boolean mayStart(ReplayPlaybackRequest request,
            PlaybackSessionAuthority authority, PlaybackSessionAuthority.Session liveTarget,
            PlaybackHealthGate.SessionKey currentLiveSession,
            PlaybackReleaseBarrier releaseBarrier, boolean decoderAvailable,
            boolean activityStarted, boolean playbackLocked) {
        return releaseBarrier != null
                && releaseBarrier.state() == PlaybackReleaseBarrier.State.RELEASED
                && mayStart(request, authority, liveTarget, currentLiveSession,
                        true, decoderAvailable, activityStarted, playbackLocked);
    }

    /** Atomically publish REPLAY only after the complete engine barrier succeeds. */
    public static PlaybackSessionAuthority.Session beginReplayTarget(
            ReplayPlaybackRequest request, PlaybackSessionAuthority authority,
            PlaybackSessionAuthority.Session capturedLiveTarget,
            PlaybackHealthGate.SessionKey currentLiveSession,
            PlaybackReleaseBarrier releaseBarrier, boolean decoderAvailable,
            boolean activityStarted, boolean playbackLocked) {
        if (!mayStart(request, authority, capturedLiveTarget, currentLiveSession,
                releaseBarrier, decoderAvailable, activityStarted, playbackLocked)) return null;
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
     * own this exact REPLAY target and the same generation as the engine key.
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
                && replayTarget.generation == currentSession.generation
                && replayTarget.mediaId.equals(currentSession.mediaId)
                && authority.isCurrent(replayTarget)
                && mayRestore(request, currentSession, replaySession,
                        replayReleaseConfirmed, currentChannelKey, currentSourceKey,
                        activityStarted, playbackLocked);
    }

    /** Runtime restore admission requires the replay engine barrier itself to be RELEASED. */
    public static boolean mayRestore(ReplayPlaybackRequest request,
            PlaybackSessionAuthority authority, PlaybackSessionAuthority.Session replayTarget,
            PlaybackHealthGate.SessionKey currentSession,
            PlaybackHealthGate.SessionKey replaySession,
            PlaybackReleaseBarrier releaseBarrier, String currentChannelKey,
            String currentSourceKey, boolean activityStarted, boolean playbackLocked) {
        return releaseBarrier != null
                && releaseBarrier.state() == PlaybackReleaseBarrier.State.RELEASED
                && mayRestore(request, authority, replayTarget, currentSession, replaySession,
                        true, currentChannelKey, currentSourceKey, activityStarted, playbackLocked);
    }

}
