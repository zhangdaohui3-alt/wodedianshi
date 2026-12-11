package com.wodedianshi.tv;

/**
 * Immutable replay intent prepared from one exact China-scoped programme route.
 * It captures the live identity before decoder handoff; MainActivity remains the
 * only playback/session owner and supplies the new generation when starting it.
 */
public final class ReplayPlaybackRequest {
    public final String endpoint;
    public final String title;
    public final String canonicalChannelId;
    public final String originLiveCanonicalChannelId;
    public final String tvgId;
    public final String originLiveTvgId;
    public final String originLiveMediaId;
    public final String originLiveSourceUrl;
    public final String replayPlaylistSourceId;
    public final String originPlaylistSourceId;
    public final long originLiveGeneration;
    public final long programmeStartMillis;
    public final long programmeEndMillis;

    private ReplayPlaybackRequest(String endpoint, String title, String canonicalChannelId,
            String originLiveCanonicalChannelId, String tvgId, String originLiveTvgId, String originLiveMediaId, String originLiveSourceUrl,
            String replayPlaylistSourceId, String originPlaylistSourceId, long originLiveGeneration,
            long programmeStartMillis, long programmeEndMillis) {
        this.endpoint=clean(endpoint);
        this.title=clean(title);
        this.canonicalChannelId=clean(canonicalChannelId);
        this.originLiveCanonicalChannelId=clean(originLiveCanonicalChannelId);
        this.tvgId=clean(tvgId);
        this.originLiveTvgId=clean(originLiveTvgId);
        this.originLiveMediaId=clean(originLiveMediaId);
        this.originLiveSourceUrl=clean(originLiveSourceUrl);
        this.replayPlaylistSourceId=clean(replayPlaylistSourceId);
        this.originPlaylistSourceId=clean(originPlaylistSourceId);
        this.originLiveGeneration=originLiveGeneration;
        this.programmeStartMillis=programmeStartMillis;
        this.programmeEndMillis=programmeEndMillis;
    }

    public static ReplayPlaybackRequest create(
            ReplayProgrammeCatalog.Programme programme,
            ReplayProgrammeCandidatePolicy.Candidate route,
            String canonicalChannelId, String tvgId, String originLiveMediaId,
            String originLiveSourceUrl, String replayPlaylistSourceId,
            String originPlaylistSourceId, long originLiveGeneration) {
        return create(programme,route,canonicalChannelId,canonicalChannelId,tvgId,tvgId,
                originLiveMediaId,originLiveSourceUrl,replayPlaylistSourceId,
                originPlaylistSourceId,originLiveGeneration);
    }

    /** EPG provider TVG ID and original live channel TVG ID are distinct identities. */
    /** Backward-compatible factory: replay target and live origin are the same channel. */
    public static ReplayPlaybackRequest create(
            ReplayProgrammeCatalog.Programme programme,
            ReplayProgrammeCandidatePolicy.Candidate route,
            String canonicalChannelId, String tvgId, String originLiveTvgId,
            String originLiveMediaId, String originLiveSourceUrl,
            String replayPlaylistSourceId, String originPlaylistSourceId,
            long originLiveGeneration) {
        return create(programme,route,canonicalChannelId,canonicalChannelId,tvgId,
                originLiveTvgId,originLiveMediaId,originLiveSourceUrl,
                replayPlaylistSourceId,originPlaylistSourceId,originLiveGeneration);
    }

    /** Replay target and original live channel have independent Room identities. */
    public static ReplayPlaybackRequest create(
            ReplayProgrammeCatalog.Programme programme,
            ReplayProgrammeCandidatePolicy.Candidate route,
            String canonicalChannelId, String originLiveCanonicalChannelId,
            String tvgId, String originLiveTvgId,
            String originLiveMediaId, String originLiveSourceUrl,
            String replayPlaylistSourceId, String originPlaylistSourceId,
            long originLiveGeneration) {
        if(programme==null||route==null||!route.isReady()||route.request==null
                ||!route.request.isReady()||empty(route.endpoint)||empty(programme.title)
                ||empty(canonicalChannelId)||empty(originLiveCanonicalChannelId)||empty(tvgId)
                ||empty(originLiveMediaId)||empty(originLiveSourceUrl)||empty(replayPlaylistSourceId)
                ||originLiveGeneration<0L||programme.endMillis<=programme.startMillis
                ||!canonicalChannelId.equals(route.request.channelId)
                ||!tvgId.equals(programme.providerChannelId)
                ||!replayPlaylistSourceId.equals(route.request.providerId)
                ||route.request.programmeStartMillis<=0L
                ||route.request.programmeEndMillis<=route.request.programmeStartMillis)
            return null;
        // The request may carry a source-declared catchupCorrection. It must be
        // the same bounded offset on both programme edges; this preserves exact
        // programme identity without rejecting a legitimately corrected window.
        final long startCorrection, endCorrection;
        try {
            startCorrection = Math.subtractExact(
                    route.request.programmeStartMillis, programme.startMillis);
            endCorrection = Math.subtractExact(
                    route.request.programmeEndMillis, programme.endMillis);
        } catch (ArithmeticException overflow) {
            return null;
        }
        if (startCorrection != endCorrection
                || startCorrection < -12L * 60L * 60L * 1000L
                || startCorrection > 14L * 60L * 60L * 1000L) return null;
        return new ReplayPlaybackRequest(route.endpoint,programme.title,canonicalChannelId,
                originLiveCanonicalChannelId,tvgId,originLiveTvgId,originLiveMediaId,originLiveSourceUrl,replayPlaylistSourceId,
                originPlaylistSourceId,originLiveGeneration,programme.startMillis,programme.endMillis);
    }

    /** Replay gets a fresh owner generation; it can never reuse the live generation. */
    public String mediaIdForGeneration(long replayGeneration) {
        if(replayGeneration<=originLiveGeneration)
            throw new IllegalArgumentException("Replay generation must advance the live session");
        return "replay:"+replayGeneration+":"+programmeStartMillis+":"+programmeEndMillis;
    }

    public com.wodedianshi.domain.recovery.ReplayLiveRestorePolicy.Snapshot
            restoreSnapshot(long replayGeneration) {
        return new com.wodedianshi.domain.recovery.ReplayLiveRestorePolicy.Snapshot(
                originLiveGeneration,replayGeneration,originLiveTvgId,originLiveSourceUrl,
                originPlaylistSourceId,originLiveCanonicalChannelId);
    }

    public boolean stillMatchesLive(long generation,String mediaId,String channelId,
            String sourceUrl,String currentTvgId) {
        return generation==originLiveGeneration
                &&originLiveMediaId.equals(clean(mediaId))
                &&originLiveCanonicalChannelId.equals(clean(channelId))
                &&originLiveSourceUrl.equals(clean(sourceUrl))
                &&originLiveTvgId.equals(clean(currentTvgId));
    }

    private static String clean(String value){return value==null?"":value.trim();}
    private static boolean empty(String value){return clean(value).isEmpty();}
}
