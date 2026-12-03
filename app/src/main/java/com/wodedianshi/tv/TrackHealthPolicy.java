package com.wodedianshi.tv;

/** Rejects live sources that cannot provide both expected audio and video tracks. */
public final class TrackHealthPolicy {
    private TrackHealthPolicy() {}

    /** TV success requires both output paths, not merely a decoded first frame.
     * Audio advancement is an engine signal, not proof of audible speaker output. */
    public static boolean hasConfirmedTvOutput(boolean audioPresent, boolean audioSupported,
            boolean audioSelected, boolean audioAdvancing, boolean videoPresent,
            boolean videoSupported, boolean videoSelected, boolean firstFrameRendered) {
        return audioPresent && audioSupported && audioSelected && audioAdvancing
                && videoPresent && videoSupported && videoSelected && firstFrameRendered;
    }

    /** Keep continuous READY time independent from the recurring recovery-budget refresh. */
    public static boolean canGrantStableDiscovery(boolean confirmedOutput,
            long readyAt, long lastInteractionAt, long lastAdvanceAt, long lastVideoAt, long now) {
        return confirmedOutput && readyAt > 0L && now - readyAt >= 30000L
                && now - lastInteractionAt >= 20000L
                && lastAdvanceAt > 0L && now >= lastAdvanceAt && now - lastAdvanceAt < 5000L
                && lastVideoAt > 0L && now >= lastVideoAt && now - lastVideoAt < 5000L;
    }

    /** A new or reset counter is a baseline, not evidence for the current tune. */
    static boolean renderedCounterAdvanced(boolean sameCounter,int previous,int current) {
        return sameCounter&&previous>=0&&current>previous;
    }
    static boolean recentRenderedCounter(long lastAdvanceAt,long now) {
        return lastAdvanceAt>0L&&now>=lastAdvanceAt&&now-lastAdvanceAt<15000L;
    }
    /** A delayed watchdog alone is not proof of a frozen renderer. Require
     * two unchanged observations after a demonstrated advance in this epoch. */
    static boolean renderedCounterStalled(long lastAdvanceAt,long now,int stationaryChecks) {
        return stationaryChecks>=2&&lastAdvanceAt>0L&&now>=lastAdvanceAt
                &&now-lastAdvanceAt>=20000L;
    }
    static boolean audioWarningQuiet(long warningAt,long now) {
        return warningAt==0L||(warningAt>0L&&now>=warningAt&&now-warningAt>=30000L);
    }

    /** A normal VLC observation follows the 12s poll plus at most 8s
     * native query budget. A longer gap cannot extend the old health epoch. */
    static boolean vlcHealthIntervalFresh(long previousAt,long now){
        return previousAt>0L&&now>previousAt&&now-previousAt<=20000L;
    }

    /** An advancing engine clock strengthens the discovery gate, but is not
     * proof of physical output. Unknown, reset or stationary clocks yield. */
    static boolean vlcClockAdvanced(long previousMs,long currentMs) {
        return previousMs>0L&&currentMs>previousMs&&currentMs-previousMs>=250L;
    }

    /** Both output paths must advance between observations. Unknown, reset,
     * wrapped or stationary counters are not affirmative playback evidence. */
    static boolean vlcOutputsAdvanced(long previousVideo,long previousAudio,
            long currentVideo,long currentAudio) {
        return previousVideo>=0L&&previousAudio>=0L
                &&currentVideo>previousVideo&&currentAudio>previousAudio;
    }

    /** Track a native counter only after it has demonstrated real progression.
     * Unknown or reset counters invalidate evidence instead of causing failover.
     * Two full stationary observations at the existing 12s poll cadence are
     * required after proven output. No inference from startup zero counters. */
    static final class VlcCounterProgress {
        private long previous=-1L;
        private boolean proven;
        private int stationary;
        boolean observe(long value) {
            if(value<0L||previous<0L||value<previous){
                reset();
                previous=value;
                return false;
            }
            boolean advanced=value>previous;
            previous=value;
            if(advanced){proven=true;stationary=0;}
            else if(proven)stationary=Math.min(2,stationary+1);
            return advanced;
        }
        boolean stalled(){return proven&&stationary>=2;}
        void reset(){previous=-1L;proven=false;stationary=0;}
    }

    /** Continuous requested buffering, independent of READY stall detection.
     * A pause or a state change starts a new observation epoch. */
    static long vodBufferingSince(long previous,boolean buffering,long now){
        if(!buffering||now<=0L)return 0L;
        return previous>0L&&previous<=now?previous:now;
    }

    static boolean vodBufferingExpired(long since,long now){
        return since>0L&&now>=since&&now-since>=45000L;
    }

    /** A Playing event alone must not dismiss the video startup deadline.
     * Vout is still only an engine signal, not a rendered-frame guarantee. */
    static boolean vlcVodStartupConfirmed(boolean playing,boolean videoOutput) {
        return playing&&videoOutput;
    }

    /** Permission for bounded discovery only, not proof of rendered pixels or audible sound. */
    public static boolean canGrantVlcDiscovery(boolean videoOutput, boolean audioSelected,
            boolean buffering, boolean reportsPlaying, int consecutiveChecks,
            long lastInteractionAt, long now) {
        return videoOutput && audioSelected && !buffering && reportsPlaying
                && consecutiveChecks >= 2 && now >= lastInteractionAt
                && now - lastInteractionAt >= 20000L;
    }

    public static boolean canRefreshRecoveryBudget(boolean confirmedOutput,
            long readyAt, long lastAdvanceAt, long lastVideoAt, long now) {
        return confirmedOutput && readyAt > 0L && now - readyAt >= 120000L
                && lastAdvanceAt > 0L && now >= lastAdvanceAt && now - lastAdvanceAt < 15000L
                && lastVideoAt > 0L && now >= lastVideoAt && now - lastVideoAt < 20000L;
    }

    public static long initialTrackCheckDelayMs(boolean usableAudioTrack, boolean usableVideoTrack) {
        return usableAudioTrack && usableVideoTrack ? 12000L : 8000L;
    }

    /** If track selection recovered during the early metadata check, keep the
     * original advancement grace. This extra check is allowed only once. */
    public static long remainingAudioGraceMs(boolean earlyCheck, boolean usableAudioTrack,
            boolean usableVideoTrack, boolean audioAdvancing) {
        return earlyCheck && usableAudioTrack && usableVideoTrack && !audioAdvancing
                ? 4000L : 0L;
    }

    /** A television source without either usable audio or usable video is not healthy. */
    public static boolean shouldFailoverForTrackHealth(boolean missingAudio, boolean missingVideo) {
        return missingAudio || missingVideo;
    }
}
