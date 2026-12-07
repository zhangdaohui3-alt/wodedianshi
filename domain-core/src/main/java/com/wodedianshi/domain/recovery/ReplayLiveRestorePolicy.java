package com.wodedianshi.domain.recovery;

/**
 * Fail-closed identity gate for restoring the live route captured before replay.
 * This is a value/decision helper only; MainActivity's existing playbackGeneration
 * remains the sole session authority and performs the actual catalogue lookup.
 */
public final class ReplayLiveRestorePolicy {
    private ReplayLiveRestorePolicy() {}

    public static final class Snapshot {
        public final long liveGeneration;
        public final long replayGeneration;
        public final String tvgId;
        public final String sourceUrl;
        public final String playlistSourceId;
        public final String canonicalChannelId;

        public Snapshot(long liveGeneration, long replayGeneration, String tvgId,
                String sourceUrl, String playlistSourceId) {
            if (liveGeneration < 0L || replayGeneration <= liveGeneration) {
                throw new IllegalArgumentException("Replay must advance the live playback generation");
            }
            this(liveGeneration,replayGeneration,tvgId,sourceUrl,playlistSourceId,"");
        }

        public Snapshot(long liveGeneration,long replayGeneration,String tvgId,
                String sourceUrl,String playlistSourceId,String canonicalChannelId) {
            if(liveGeneration<0L||replayGeneration<=liveGeneration)
                throw new IllegalArgumentException("Replay must advance the live playback generation");
            this.liveGeneration=liveGeneration;
            this.replayGeneration=replayGeneration;
            this.tvgId=clean(tvgId);
            this.sourceUrl=clean(sourceUrl);
            this.playlistSourceId=clean(playlistSourceId);
            this.canonicalChannelId=clean(canonicalChannelId);
        }

        public boolean hasRestorableIdentity() {
            return !tvgId.isEmpty() && !sourceUrl.isEmpty();
        }
    }

    /**
     * Restore only while the exact replay session still owns playback and the
     * original explicit channel/source identity is still present. Channel-name
     * matching and numeric source-index matching are deliberately forbidden.
     */
    public static boolean canRestore(Snapshot snapshot, long activeGeneration,
            String activeMediaId, String expectedReplayMediaId,
            String currentTvgId, String currentSourceUrl) {
        if (snapshot == null || !snapshot.hasRestorableIdentity()) return false;
        if (activeGeneration != snapshot.replayGeneration) return false;
        if (clean(activeMediaId).isEmpty()
                || !clean(activeMediaId).equals(clean(expectedReplayMediaId))) return false;
        if (!snapshot.tvgId.equals(clean(currentTvgId))) return false;
        if (!snapshot.sourceUrl.equals(clean(currentSourceUrl))) return false;
        return true;
    }

    /** Stronger restore gate for callers that captured canonical Room and playlist identities. */
    public static boolean canRestore(Snapshot snapshot,long activeGeneration,
            String activeMediaId,String expectedReplayMediaId,String currentTvgId,
            String currentSourceUrl,String currentCanonicalChannelId,
            String currentPlaylistSourceId) {
        if(!canRestore(snapshot,activeGeneration,activeMediaId,expectedReplayMediaId,
                currentTvgId,currentSourceUrl))return false;
        if(!snapshot.canonicalChannelId.isEmpty()
                &&!snapshot.canonicalChannelId.equals(clean(currentCanonicalChannelId)))return false;
        return snapshot.playlistSourceId.isEmpty()
                ||snapshot.playlistSourceId.equals(clean(currentPlaylistSourceId));
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
