package com.wodedianshi.domain;

import com.wodedianshi.domain.core.recovery.ModuleRecoveryPolicy;
import com.wodedianshi.domain.recovery.PlaybackRecoveryPolicy;
import com.wodedianshi.domain.recovery.ReplayPlaybackHandoffPolicy;

/**
 * The single pure-Java decision entry point for the playback-recovery slice.
 * Adapters execute decisions through the existing playback owner; this class
 * never touches players, decoders, UI, schedulers, or persistence.
 */
public final class SystemIntelligenceCoordinator {
    public enum ExecutionStatus { SUCCEEDED, FAILED, CANCELLED }

    public static final class PlaybackFailureEvent {
        public final String eventId;
        public final long sessionGeneration;
        public final String mediaId;
        public final PlaybackRecoveryPolicy.Failure failure;

        public PlaybackFailureEvent(String eventId, long sessionGeneration, String mediaId,
                                    PlaybackRecoveryPolicy.Failure failure) {
            if (isBlank(eventId) || isBlank(mediaId) || sessionGeneration < 0 || failure == null) {
                throw new IllegalArgumentException("event identity, non-negative generation and failure are required");
            }
            this.eventId = eventId;
            this.sessionGeneration = sessionGeneration;
            this.mediaId = mediaId;
            this.failure = failure;
        }
    }

    /** Immutable facts from the existing playback owner; no duplicated ownership state. */
    public static final class PlaybackSnapshot {
        public final long sessionGeneration;
        public final String mediaId;
        public final boolean playbackActive;
        public final boolean networkAvailable;
        public final boolean decoderReleaseConfirmed;
        public final boolean alternateEngineAvailable;
        public final boolean alternateSourceAvailable;
        public final boolean alternateChannelAvailable;
        public final int sameSourceAttempts;
        public final int alternateEngineAttempts;
        public final boolean sameSourceRetrySupported;

        public PlaybackSnapshot(long sessionGeneration, String mediaId, boolean playbackActive,
                boolean networkAvailable, boolean decoderReleaseConfirmed,
                boolean alternateEngineAvailable, boolean alternateSourceAvailable,
                boolean alternateChannelAvailable, int sameSourceAttempts,
                int alternateEngineAttempts, boolean sameSourceRetrySupported) {
            if (sessionGeneration < 0 || sameSourceAttempts < 0 || alternateEngineAttempts < 0
                    || mediaId == null) {
                throw new IllegalArgumentException("invalid playback snapshot");
            }
            this.sessionGeneration = sessionGeneration;
            this.mediaId = mediaId;
            this.playbackActive = playbackActive;
            this.networkAvailable = networkAvailable;
            this.decoderReleaseConfirmed = decoderReleaseConfirmed;
            this.alternateEngineAvailable = alternateEngineAvailable;
            this.alternateSourceAvailable = alternateSourceAvailable;
            this.alternateChannelAvailable = alternateChannelAvailable;
            this.sameSourceAttempts = sameSourceAttempts;
            this.alternateEngineAttempts = alternateEngineAttempts;
            this.sameSourceRetrySupported = sameSourceRetrySupported;
        }
    }

    public static final class SystemDecision {
        public final String eventId;
        public final long sessionGeneration;
        public final String mediaId;
        public final PlaybackRecoveryPolicy.Action action;
        public final long delayMs;
        public final String reason;

        private SystemDecision(PlaybackFailureEvent event, PlaybackRecoveryPolicy.Decision decision) {
            this.eventId = event.eventId;
            this.sessionGeneration = event.sessionGeneration;
            this.mediaId = event.mediaId;
            this.action = decision.action;
            this.delayMs = decision.delayMs;
            this.reason = decision.reason;
        }
    }

    private final PlaybackRecoveryPolicy playbackPolicy;
    private final ReplayPlaybackHandoffPolicy replayHandoffPolicy;
    private PlaybackFailureEvent pendingEvent;
    private SystemDecision lastDecision;
    private boolean executionInFlight;
    // Keep a small bounded tombstone set so a late duplicate cannot restart a
    // recovery after its original execution has already completed.
    private final java.util.LinkedHashSet<String> completedEventIds = new java.util.LinkedHashSet<>();
    private static final int MAX_COMPLETED_EVENT_IDS = 64;

    public SystemIntelligenceCoordinator() { this(new PlaybackRecoveryPolicy()); }

    /**
     * The same global intelligence entry point also arbitrates module-scoped
     * background recovery. Platform adapters execute the returned decision;
     * this layer remains pure Java and owns no worker or persistence state.
     */
    public static ModuleRecoveryPolicy.Decision decideModuleRecovery(
            ModuleRecoveryPolicy.Input input) {
        return ModuleRecoveryPolicy.decide(input);
    }

    SystemIntelligenceCoordinator(PlaybackRecoveryPolicy playbackPolicy) {
        if (playbackPolicy == null) throw new IllegalArgumentException("policy is required");
        this.playbackPolicy = playbackPolicy;
        this.replayHandoffPolicy = new ReplayPlaybackHandoffPolicy();
    }

    /**
     * Route replay handoff decisions through the same global intelligence entry
     * point as playback recovery. The existing playback owner supplies its phase,
     * generation and release evidence, then executes the returned action.
     */
    public ReplayPlaybackHandoffPolicy.Decision onReplayHandoff(
            ReplayPlaybackHandoffPolicy.Input input) {
        return replayHandoffPolicy.decide(input);
    }

    /** Accept one fault for the active session; duplicate event IDs are idempotent. */
    public synchronized SystemDecision onPlaybackFailure(
            PlaybackFailureEvent event, PlaybackSnapshot snapshot) {
        if (event == null || snapshot == null) throw new IllegalArgumentException("event and snapshot are required");
        if (completedEventIds.contains(event.eventId)) {
            return decision(event, PlaybackRecoveryPolicy.Action.NO_OP,
                    "event was already completed");
        }
        if (!matches(event, snapshot)) {
            return decision(event, PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT,
                    "event does not match active playback identity");
        }
        // A current event may supersede a waiting fault from the previous
        // session. First validate the incoming event so a stale callback cannot
        // evict the active session's pending recovery.
        if (pendingEvent != null && !matches(pendingEvent, snapshot)) {
            pendingEvent = null;
            lastDecision = null;
            executionInFlight = false;
        }
        if (pendingEvent != null) {
            if (pendingEvent.eventId.equals(event.eventId)) {
                // A failed execution remains pending for fresh-snapshot
                // reevaluation, but a duplicate callback must not replay the
                // previous decision while no execution is currently owned.
                return executionInFlight ? lastDecision
                        : decision(event, PlaybackRecoveryPolicy.Action.NO_OP,
                                "event is awaiting reevaluation after failed execution");
            }
            return decision(event, PlaybackRecoveryPolicy.Action.NO_OP,
                    "another playback recovery event is already owned");
        }
        pendingEvent = event;
        return evaluate(snapshot);
    }

    /** Re-evaluate a waiting event after network, release, lock, or playback-state changes. */
    public synchronized SystemDecision onEnvironmentChanged(PlaybackSnapshot snapshot) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot is required");
        if (pendingEvent == null) return null;
        if (!matches(pendingEvent, snapshot)) {
            PlaybackFailureEvent expired = pendingEvent;
            pendingEvent = null;
            lastDecision = null;
            executionInFlight = false;
            return decision(expired, PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT,
                    "pending recovery expired because playback identity changed");
        }
        if (executionInFlight) return null;
        return evaluate(snapshot);
    }

    /** Accept only the result for the exact decision currently awaiting execution. */
    public synchronized boolean onExecutionResult(SystemDecision decision, ExecutionStatus status,
                                                   long sessionGeneration, String mediaId) {
        if (decision == null || decision != lastDecision || status == null
                || pendingEvent == null || !executionInFlight
                || !pendingEvent.eventId.equals(decision.eventId)
                || decision.sessionGeneration != sessionGeneration
                || pendingEvent.sessionGeneration != sessionGeneration
                || mediaId == null || !pendingEvent.mediaId.equals(mediaId)
                || !pendingEvent.mediaId.equals(decision.mediaId)) return false;
        executionInFlight = false;
        if (status != ExecutionStatus.FAILED) {
            rememberCompletedEvent(pendingEvent.eventId);
            pendingEvent = null;
            lastDecision = null;
        }
        return true;
    }

    /** True only when this caller still owns the exact pending event identity. */
    public synchronized boolean ownsPendingPlaybackEvent(String eventId, long sessionGeneration,
                                                           String mediaId) {
        return pendingEvent != null && eventId != null && mediaId != null
                && pendingEvent.eventId.equals(eventId)
                && pendingEvent.sessionGeneration == sessionGeneration
                && pendingEvent.mediaId.equals(mediaId);
    }

    public synchronized boolean hasPendingPlaybackEvent() { return pendingEvent != null; }
    public synchronized boolean isExecutionInFlight() { return executionInFlight; }

    private SystemDecision evaluate(PlaybackSnapshot snapshot) {
        PlaybackRecoveryPolicy.Input input = new PlaybackRecoveryPolicy.Input(
                snapshot.sessionGeneration, pendingEvent.sessionGeneration,
                snapshot.playbackActive, snapshot.networkAvailable,
                snapshot.decoderReleaseConfirmed, snapshot.alternateEngineAvailable,
                snapshot.alternateSourceAvailable, snapshot.alternateChannelAvailable,
                pendingEvent.failure, snapshot.sameSourceAttempts,
                snapshot.alternateEngineAttempts, snapshot.sameSourceRetrySupported);
        PlaybackRecoveryPolicy.Decision proposed = playbackPolicy.decide(input);
        SystemDecision result = new SystemDecision(pendingEvent, proposed);
        lastDecision = result;
        executionInFlight = requiresExecution(proposed.action);
        if (proposed.action == PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT
                || proposed.action == PlaybackRecoveryPolicy.Action.NO_OP) {
            pendingEvent = null;
            lastDecision = null;
        }
        return result;
    }

    private static boolean requiresExecution(PlaybackRecoveryPolicy.Action action) {
        return action == PlaybackRecoveryPolicy.Action.RETRY_SAME_SOURCE
                || action == PlaybackRecoveryPolicy.Action.SWITCH_SOURCE
                || action == PlaybackRecoveryPolicy.Action.SWITCH_CHANNEL
                || action == PlaybackRecoveryPolicy.Action.SWITCH_ENGINE
                || action == PlaybackRecoveryPolicy.Action.STOP;
    }

    private void rememberCompletedEvent(String eventId) {
        completedEventIds.add(eventId);
        while (completedEventIds.size() > MAX_COMPLETED_EVENT_IDS) {
            java.util.Iterator<String> iterator = completedEventIds.iterator();
            iterator.next();
            iterator.remove();
        }
    }

    private static boolean matches(PlaybackFailureEvent event, PlaybackSnapshot snapshot) {
        return event.sessionGeneration == snapshot.sessionGeneration
                && event.mediaId.equals(snapshot.mediaId);
    }

    private static SystemDecision decision(PlaybackFailureEvent event,
            PlaybackRecoveryPolicy.Action action, String reason) {
        return new SystemDecision(event, PlaybackRecoveryPolicy.Decision.external(action, reason));
    }

    private static boolean isBlank(String value) { return value == null || value.trim().isEmpty(); }
}
