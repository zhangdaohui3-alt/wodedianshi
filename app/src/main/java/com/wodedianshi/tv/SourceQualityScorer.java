package com.wodedianshi.tv;

import java.util.Locale;

/**
 * Small, pure scoring helper for source labels.
 *
 * This deliberately scores only hints present in a URL. Real playback
 * measurements remain the stronger signal in MainActivity's QoE ranking.
 */
public final class SourceQualityScorer {
    private SourceQualityScorer() {}

    /** The worker persists -500 when a current media preflight fails. */
    public static boolean isFailedProbeScore(double probeScore) {
        return probeScore <= -500.0d;
    }

    // Pacing controls the reader, not the origin. A successful paced sample
    // proves media structure but cannot measure available throughput or latency.
    static int preflightSpeedBonus(boolean paced,int bytes,long elapsedMs) {
        if(paced)return 150; // provisional midpoint, not measured throughput
        return (int)Math.min(300L,Math.max(0,bytes)*1000L/Math.max(1L,elapsedMs)/2048L);
    }
    static int preflightLatencyPenalty(boolean paced,long elapsedMs) {
        return paced?125:(int)Math.min(250L,Math.max(0L,elapsedMs)/20L);
    }
    static double successfulPreflightScore(boolean paced,double previous,int candidate) {
        return paced&&Double.isFinite(previous)&&previous>0.0?previous:candidate;
    }
    // A short structural screen, like paced sampling, must not replace a
    // previously measured positive quality score with a synthetic estimate.
    static double successfulPreflightScore(boolean paced,boolean provisional,double previous,int candidate) {
        return successfulPreflightScore(paced||provisional,previous,candidate);
    }
    static boolean reusableProbeMode(boolean cachedPaced,boolean viewing) {
        return viewing||!cachedPaced;
    }
    static boolean inconclusivePacedProbe(boolean paced,boolean valid) {
        return paced&&!valid;
    }

    /** One ranking contract for foreground playback and background discovery.
     * History values are read-only observations from the caller's snapshot. */
    static double rankScore(String url,org.json.JSONObject probes,
            java.util.function.Function<String,org.json.JSONObject> history,long now){
        String key=StableKey.url(url);
        double probe=probes.optDouble(key,0.0);
        // Give Migu a meaningful preference among comparable healthy routes.
        // The measured resolution/throughput score still decides when the gap is real.
        double score=probe+labelScore(url)*0.01+(isMiguSource(url)?180.0d:0.0d);
        // A failed current media probe must not be rescued by old playback history.
        if(isFailedProbeScore(probe))return score;
        org.json.JSONObject m=history.apply(key);
        if(m==null||m.optInt("attempts",0)<2)return score;
        int attempts=Math.max(1,m.optInt("attempts",0));
        int warnings=m.optInt("audioCodecErrors",0)+m.optInt("audioSinkErrors",0)+m.optInt("videoCodecErrors",0);
        double adjustment=SourceQoeScoringPolicy.adjustment(attempts,m.optInt("ready",0),
            m.optInt("firstFrames",0),m.optInt("stablePlays",0),m.optInt("failures",0),
            m.optInt("buffers",0),m.optLong("avgReadyMs",0L),m.optLong("avgFirstFrameMs",0L),warnings);
        return score+adjustment*SourceQoeScoringPolicy.historyWeight(m.optLong("updated",0L),now)
            +SourceQoeScoringPolicy.recentSuccessBonus(m.optLong("lastFirstFrame",0L),m.optLong("lastStable",0L),now);
    }

    /**
     * Migu/China Mobile Video is a preferred live-TV origin. The bonus is only
     * a ranking hint: a failed current probe remains failed and is never rescued
     * by this label. Measured playback health still contributes independently.
     */
    public static boolean isMiguSource(String source) {
        if (source == null || source.trim().isEmpty()) return false;
        try {
            java.net.URI uri = java.net.URI.create(source.trim());
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            // The public Migu playlist uses channel-ID resolver URLs on this
            // GitHub Pages path; the final cmvideo URL is only known after redirect.
            String path = uri.getPath();
            // Only numeric channel-ID resolver paths are Migu streams.
            // The feed's interface.txt index is not itself a playable channel.
            if (host.equals("develop202.github.io") && path != null
                    && path.matches("/migu_video/[0-9]{5,}"))
                return true;
            return host.equals("cmvideo.cn") || host.endsWith(".cmvideo.cn")
                    || host.equals("migu.cn") || host.endsWith(".migu.cn")
                    || host.equals("migu.com") || host.endsWith(".migu.com")
                    || host.equals("miguvideo.cn") || host.endsWith(".miguvideo.cn")
                    || host.equals("miguvideo.com") || host.endsWith(".miguvideo.com");
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static int labelScore(String source) {
        if (source == null) return 0;
        String u = source.toLowerCase(Locale.ROOT);
        int score = 0;
        if (u.matches(".*(?:1080p|1080i|fullhd|full-hd).*")) score = 1200;
        else if (u.contains("master_5000") || u.contains("5000k") || u.contains("5000kbps")) score = 1150;
        else if (u.matches(".*(?:720p|720i|hd720).*")) score = 1000;
        else if (u.contains("master_4000") || u.contains("4000k") || u.contains("4000kbps")) score = 950;
        else if (u.contains("master_3000") || u.contains("3000k") || u.contains("3000kbps")) score = 900;
        else if (u.contains("master_2300") || u.contains("2300k") || u.contains("2300kbps")) score = 850;
        else if (u.matches(".*(?:576p|576i|480p|480i).*")) score = 600;
        else if (u.matches(".*(?:360p|240p).*")) score = 300;
        // Migu is a first-choice source when present, but not a playback guarantee.
        return score + (isMiguSource(source) ? 1600 : 0);
    }
}
