package com.wodedianshi.tv;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Per-source health and cooldown tracking for catalogue discovery.
 * A successful metadata probe is intentionally distinct from verified playback.
 */
public final class VodSourceHealthTracker {
    public enum FailureKind {
        NETWORK, TIMEOUT, RATE_LIMIT, INVALID_CONFIG, INVALID_RESPONSE, PLAYBACK
    }

    public enum Availability {
        HEALTHY, DEGRADED, OPEN, HALF_OPEN, DISABLED
    }

    public static final class Snapshot {
        public final String sourceId;
        public final Availability availability;
        public final int consecutiveFailures;
        public final int successCount;
        public final int failureCount;
        public final long lastSuccessAtMillis;
        public final long lastFailureAtMillis;
        public final long cooldownUntilMillis;
        public final long lastLatencyMillis;
        public final long averageLatencyMillis;
        public final boolean playbackVerified;
        public final boolean probeSucceeded;
        public final String lastFailure;

        private Snapshot(String sourceId, State state) {
            this.sourceId=sourceId;
            this.availability=state.disabled?Availability.DISABLED:
                    state.probeInFlight?Availability.HALF_OPEN:
                    state.openUntil>0?Availability.OPEN:
                    state.consecutiveFailures>0?Availability.DEGRADED:Availability.HEALTHY;
            this.consecutiveFailures=state.consecutiveFailures;
            this.successCount=state.successCount;
            this.failureCount=state.failureCount;
            this.lastSuccessAtMillis=state.lastSuccessAtMillis;
            this.lastFailureAtMillis=state.lastFailureAtMillis;
            this.cooldownUntilMillis=state.openUntil;
            this.lastLatencyMillis=state.lastLatencyMillis;
            this.averageLatencyMillis=state.latencySamples==0?0:
                    state.totalLatencyMillis/state.latencySamples;
            this.playbackVerified=state.playbackVerified;
            this.probeSucceeded=state.probeSucceeded;
            this.lastFailure=state.lastFailure;
        }
    }

    private static final class State {
        int consecutiveFailures,successCount,failureCount,latencySamples;
        long openUntil,lastSuccessAtMillis,lastFailureAtMillis,lastLatencyMillis,totalLatencyMillis;
        boolean probeInFlight,disabled,playbackVerified,probeSucceeded;
        String lastFailure="";
    }

    private final Map<String,State> states=new HashMap<>();
    private final int failureThreshold;
    private final long baseCooldownMillis,maxCooldownMillis;
    private final LongSupplier clock;

    public VodSourceHealthTracker() {
        this(3,15000L,5*60*1000L,System::currentTimeMillis);
    }

    public VodSourceHealthTracker(int failureThreshold,long baseCooldownMillis,
                                  long maxCooldownMillis,LongSupplier clock) {
        if(failureThreshold<1 || baseCooldownMillis<1 || maxCooldownMillis<baseCooldownMillis
                || clock==null) throw new IllegalArgumentException("invalid health tracker configuration");
        this.failureThreshold=failureThreshold;
        this.baseCooldownMillis=baseCooldownMillis;
        this.maxCooldownMillis=maxCooldownMillis;
        this.clock=clock;
    }

    /** True when a normal request or the single post-cooldown recovery probe may run. */
    public synchronized boolean tryAcquire(String sourceId) {
        State state=requireState(sourceId);
        if(state.disabled) return false;
        long now=clock.getAsLong();
        if(state.openUntil>0) {
            if(now<state.openUntil) return false;
            if(state.probeInFlight) return false;
            state.probeInFlight=true;
            return true;
        }
        return true;
    }

    /** A successful catalogue probe proves reachability, not that a video can play. */
    public synchronized void recordProbeSuccess(String sourceId,long latencyMillis) {
        State state=requireState(sourceId);
        recordSuccess(state,latencyMillis);
        state.probeSucceeded=true;
    }

    /** Only call after a real playback session reports rendered media. */
    public synchronized void recordPlaybackSuccess(String sourceId,long latencyMillis) {
        State state=requireState(sourceId);
        recordSuccess(state,latencyMillis);
        state.probeSucceeded=true;
        state.playbackVerified=true;
    }

    public synchronized void recordFailure(String sourceId,FailureKind kind) {
        if(kind==null) throw new IllegalArgumentException("failure kind is required");
        State state=requireState(sourceId);
        long now=clock.getAsLong();
        state.failureCount++;
        state.consecutiveFailures++;
        state.lastFailureAtMillis=now;
        state.lastFailure=kind.name();
        state.probeInFlight=false;
        if(kind==FailureKind.INVALID_CONFIG || kind==FailureKind.INVALID_RESPONSE) {
            state.disabled=true;
            state.openUntil=0L;
            return;
        }
        if(state.consecutiveFailures>=failureThreshold) {
            int exponent=Math.min(20,state.consecutiveFailures-failureThreshold);
            long cooldown=baseCooldownMillis;
            for(int i=0;i<exponent && cooldown<maxCooldownMillis;i++)
                cooldown=Math.min(maxCooldownMillis,cooldown>maxCooldownMillis/2
                        ?maxCooldownMillis:cooldown*2);
            state.openUntil=now+cooldown;
        }
    }

    public synchronized void releaseProbe(String sourceId) {
        State state=requireState(sourceId);
        state.probeInFlight=false;
    }

    public synchronized Snapshot snapshot(String sourceId) {
        return new Snapshot(sourceId,states.getOrDefault(requireId(sourceId),new State()));
    }

    /** Rehydrates the minimal circuit-breaker state stored in the local catalogue database. */
    public synchronized void restorePersisted(String sourceId,int consecutiveFailures,
            long lastSuccessAtMillis,long lastFailureAtMillis,long cooldownUntilMillis,
            String lastFailure) {
        String id=requireId(sourceId);
        State state=states.get(id);
        if(state==null) { state=new State(); states.put(id,state); }
        state.consecutiveFailures=Math.max(0,consecutiveFailures);
        state.lastSuccessAtMillis=Math.max(0,lastSuccessAtMillis);
        state.lastFailureAtMillis=Math.max(0,lastFailureAtMillis);
        state.openUntil=Math.max(0,cooldownUntilMillis);
        state.lastFailure=lastFailure==null?"":lastFailure.trim();
        state.disabled=FailureKind.INVALID_CONFIG.name().equals(state.lastFailure)
                || FailureKind.INVALID_RESPONSE.name().equals(state.lastFailure);
    }

    /** Explicit user re-enable after correcting a source configuration. */
    public synchronized void reset(String sourceId) {
        states.remove(requireId(sourceId));
    }

    private void recordSuccess(State state,long latencyMillis) {
        long now=clock.getAsLong();
        long latency=Math.max(0L,latencyMillis);
        state.successCount++;
        state.consecutiveFailures=0;
        state.openUntil=0L;
        state.probeInFlight=false;
        state.lastSuccessAtMillis=now;
        state.lastFailureAtMillis=0L;
        state.lastFailure="";
        state.lastLatencyMillis=latency;
        state.totalLatencyMillis+=latency;
        state.latencySamples++;
    }

    private State requireState(String sourceId) {
        String id=requireId(sourceId);
        State state=states.get(id);
        if(state==null) {
            state=new State();
            states.put(id,state);
        }
        return state;
    }

    private static String requireId(String sourceId) {
        if(sourceId==null || sourceId.trim().isEmpty())
            throw new IllegalArgumentException("source id is required");
        return sourceId.trim();
    }
}
