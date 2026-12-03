package com.wodedianshi.tv;

import com.wodedianshi.tv.resilience.PlaybackHealthGate;
import java.net.URI;

/**
 * Immutable, validated handoff value from replay resolution to the existing
 * playback session. It owns no player, Activity, view, executor, or recovery loop.
 */
public final class ReplayPlaybackRequest {
    public final String mediaId, providerId, channelId, programmeId, programmeIdentity;
    public final String title, endpoint;
    public final long programmeStartMillis, programmeEndMillis, replayStartMillis, replayEndMillis;
    public final PlaybackHealthGate.SessionKey originLiveSession;
    /** Exact UI/source route captured before async resolution; -1/empty means not restorable. */
    public final int originChannelIndex;
    public final String originSourceKey;

    private ReplayPlaybackRequest(ReplayResolutionCoordinator.Result resolution,
            ReplayProgrammeEligibility.Eligible eligible, String title,
            PlaybackHealthGate.SessionKey originLiveSession,
            int originChannelIndex, String originSourceKey) {
        providerId = eligible.providerId;
        channelId = eligible.channelId;
        programmeId = eligible.programmeId;
        programmeIdentity = eligible.programmeIdentity;
        this.title = clean(title);
        endpoint = clean(resolution.endpoint);
        programmeStartMillis = eligible.programmeStartMillis;
        programmeEndMillis = eligible.programmeEndMillis;
        replayStartMillis = eligible.replayStartMillis;
        replayEndMillis = eligible.replayEndMillis;
        this.originLiveSession = originLiveSession;
        this.originChannelIndex = originChannelIndex;
        this.originSourceKey = clean(originSourceKey);
        mediaId = "replay:" + originLiveSession.generation + ":" + providerId + ":"
                + channelId + ":" + programmeStartMillis + ":" + programmeId;
    }

    /** Creates a handoff only for the exact resolved provider and live generation. */
    public static ReplayPlaybackRequest create(ReplayResolutionCoordinator.Result resolution,
            ReplayProgrammeEligibility.Eligible eligible, String title,
            PlaybackHealthGate.SessionKey originLiveSession) {
        return create(resolution, eligible, title, originLiveSession, -1, "");
    }

    /** Captures the exact live route needed for a safe return after replay. */
    public static ReplayPlaybackRequest create(ReplayResolutionCoordinator.Result resolution,
            ReplayProgrammeEligibility.Eligible eligible, String title,
            PlaybackHealthGate.SessionKey originLiveSession,
            int originChannelIndex, String originSourceKey) {
        if (resolution == null || !resolution.isResolved() || eligible == null
                || originLiveSession == null
                || originChannelIndex < -1
                || (originChannelIndex == -1 && !clean(originSourceKey).isEmpty())
                || (originChannelIndex >= 0 && clean(originSourceKey).isEmpty())
                || !clean(resolution.providerId).equals(clean(eligible.providerId))
                || clean(eligible.channelId).isEmpty()
                || clean(eligible.programmeId).isEmpty()
                || clean(eligible.programmeIdentity).isEmpty()
                || eligible.programmeStartMillis <= 0L
                || eligible.programmeEndMillis <= eligible.programmeStartMillis
                || eligible.replayStartMillis < eligible.programmeStartMillis
                || eligible.replayEndMillis > eligible.programmeEndMillis
                || eligible.replayEndMillis <= eligible.replayStartMillis
                || !isSafeHttpEndpoint(resolution.endpoint)) return null;
        return new ReplayPlaybackRequest(resolution, eligible, title, originLiveSession,
                originChannelIndex, originSourceKey);
    }

    public boolean hasRestorableOrigin() {
        return originChannelIndex >= 0 && !originSourceKey.isEmpty();
    }

    /** Prevents a late resolution from replacing a different live generation. */
    public boolean belongsTo(PlaybackHealthGate.SessionKey currentLiveSession) {
        return originLiveSession.equals(currentLiveSession);
    }

    private static boolean isSafeHttpEndpoint(String raw) {
        try {
            URI uri = URI.create(clean(raw));
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) { return false; }
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}