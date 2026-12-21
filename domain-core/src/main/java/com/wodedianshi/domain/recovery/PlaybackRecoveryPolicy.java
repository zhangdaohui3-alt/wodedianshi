package com.wodedianshi.domain.recovery;

import java.util.Locale;

/**
 * Pure, deterministic playback-recovery decision policy.
 *
 * <p>This class deliberately performs no I/O, scheduling, player mutation, or
 * retries. It proposes deterministic actions to {@code SystemIntelligenceCoordinator},
 * the single playback-recovery decision authority. Existing live and VOD playback
 * owners remain execution adapters and may only carry out the coordinator's decision.</p>
 */
public final class PlaybackRecoveryPolicy {
    private static final int MAX_SAME_SOURCE_RETRIES = 3;
    private static final long BASE_BACKOFF_MS = 1_000L;
    private static final long MAX_BACKOFF_MS = 4_000L;

    public enum Failure {
        NETWORK, SOURCE, DECODER, ENGINE, UNKNOWN
    }

    /** Classify only explicit evidence; ambiguous errors remain UNKNOWN. */
    public static Failure classifyFailure(String errorCodeName, int httpStatus) {
        // Authentication and access-denied responses are endpoint/request-contract failures.
        // A second engine cannot reliably reproduce provider headers (notably in LibVLC),
        // so prefer another episode route instead of retrying this URL with another engine.
        if (httpStatus == 401 || httpStatus == 403 || httpStatus == 404 || httpStatus == 410) return Failure.SOURCE;
        if (httpStatus == 408 || httpStatus == 429 || (httpStatus >= 500 && httpStatus <= 599)) return Failure.NETWORK;
        String name = errorCodeName == null ? "" : errorCodeName.trim().toUpperCase(Locale.ROOT);
        if ("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED".equals(name)
                || "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT".equals(name)) return Failure.NETWORK;
        if ("ERROR_CODE_IO_FILE_NOT_FOUND".equals(name)) return Failure.SOURCE;
        // The live owner deliberately tries the independent LibVLC parser for
        // malformed manifests/containers before abandoning the endpoint.
        if ("ERROR_CODE_PARSING_MANIFEST_MALFORMED".equals(name)
                || "ERROR_CODE_PARSING_CONTAINER_MALFORMED".equals(name)) return Failure.ENGINE;
        if ("ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED".equals(name)
                || "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED".equals(name)) return Failure.ENGINE;
        if ("ERROR_CODE_DECODING_FAILED".equals(name)
                || "ERROR_CODE_DECODER_INIT_FAILED".equals(name)) return Failure.DECODER;
        // Legacy playback-owner failover callbacks now enter the same coordinator.
        if ("LIVE_PLAYER_START_FAILED".equals(name)) return Failure.ENGINE;
        if ("LIVE_SOURCE_EMPTY".equals(name)) return Failure.SOURCE;
        return Failure.UNKNOWN;
    }
    public enum Action {
        IGNORE_STALE_EVENT,
        NO_OP,
        WAIT_FOR_NETWORK,
        WAIT_FOR_DECODER_RELEASE,
        RETRY_SAME_SOURCE,
        SWITCH_SOURCE,
        SWITCH_CHANNEL,
        SWITCH_ENGINE,
        STOP
    }

    public static final class Input {
        public final long activeSessionGeneration;
        public final long eventSessionGeneration;
        public final boolean playbackActive;
        public final boolean networkAvailable;
        public final boolean decoderReleaseConfirmed;
        public final boolean alternateEngineAvailable;
        public final boolean alternateSourceAvailable;
        public final boolean alternateChannelAvailable;
        public final Failure failure;
        public final int sameSourceAttempts;
        public final int alternateEngineAttempts;
        public final boolean sameSourceRetrySupported;

        public Input(long activeSessionGeneration,
                     long eventSessionGeneration,
                     boolean playbackActive,
                     boolean networkAvailable,
                     boolean decoderReleaseConfirmed,
                     boolean alternateEngineAvailable,
                     boolean alternateSourceAvailable,
                     boolean alternateChannelAvailable,
                     Failure failure,
                     int sameSourceAttempts,
                     int alternateEngineAttempts) {
            this(activeSessionGeneration, eventSessionGeneration, playbackActive, networkAvailable,
                    decoderReleaseConfirmed, alternateEngineAvailable, alternateSourceAvailable,
                    alternateChannelAvailable, failure, sameSourceAttempts, alternateEngineAttempts, false);
        }

        public Input(long activeSessionGeneration,
                     long eventSessionGeneration,
                     boolean playbackActive,
                     boolean networkAvailable,
                     boolean decoderReleaseConfirmed,
                     boolean alternateEngineAvailable,
                     boolean alternateSourceAvailable,
                     boolean alternateChannelAvailable,
                     Failure failure,
                     int sameSourceAttempts,
                     int alternateEngineAttempts,
                     boolean sameSourceRetrySupported) {
            if (activeSessionGeneration < 0 || eventSessionGeneration < 0
                    || sameSourceAttempts < 0 || alternateEngineAttempts < 0) {
                throw new IllegalArgumentException("generation and attempt counts must be non-negative");
            }
            if (failure == null) throw new IllegalArgumentException("failure is required");
            this.activeSessionGeneration = activeSessionGeneration;
            this.eventSessionGeneration = eventSessionGeneration;
            this.playbackActive = playbackActive;
            this.networkAvailable = networkAvailable;
            this.decoderReleaseConfirmed = decoderReleaseConfirmed;
            this.alternateEngineAvailable = alternateEngineAvailable;
            this.alternateSourceAvailable = alternateSourceAvailable;
            this.alternateChannelAvailable = alternateChannelAvailable;
            this.failure = failure;
            this.sameSourceAttempts = sameSourceAttempts;
            this.alternateEngineAttempts = alternateEngineAttempts;
            this.sameSourceRetrySupported = sameSourceRetrySupported;
        }
    }

    public static final class Decision {
        public final Action action;
        public final long delayMs;
        public final String reason;

        private Decision(Action action, long delayMs, String reason) {
            this.action = action;
            this.delayMs = delayMs;
            this.reason = reason;
        }

        /** Create a coordinator-level decision that does not require policy evaluation. */
        public static Decision external(Action action, String reason) {
            if (action == null || reason == null) throw new IllegalArgumentException("action and reason are required");
            return new Decision(action, 0L, reason);
        }
    }

    public Decision decide(Input input) {
        if (input == null) throw new IllegalArgumentException("input is required");

        // Generation fencing comes first: callbacks from a previous channel
        // must never mutate or restart the currently active playback session.
        if (input.eventSessionGeneration != input.activeSessionGeneration) {
            return decision(Action.IGNORE_STALE_EVENT, 0, "stale playback session");
        }
        if (!input.playbackActive) {
            return decision(Action.NO_OP, 0, "playback is not active");
        }

        // Never acquire another decoder while the previous native/player
        // release is unconfirmed. The owner must wait for release or quarantine.
        if (!input.decoderReleaseConfirmed) {
            return decision(Action.WAIT_FOR_DECODER_RELEASE, 0, "decoder release is unconfirmed");
        }

        if (!input.networkAvailable) {
            return decision(Action.WAIT_FOR_NETWORK, 0, "network is unavailable");
        }

        switch (input.failure) {
            case NETWORK:
                // TVBox-style VOD failover: when another URL for this exact episode
                // is already known, advance immediately instead of spending seconds
                // replaying a failed endpoint. Retry the same URL only when no
                // alternate route exists; offline handling was decided above.
                if (input.alternateSourceAvailable) {
                    return decision(Action.SWITCH_SOURCE, 0, "connected network; advance to another route for the same episode");
                }
                if (input.sameSourceRetrySupported
                        && input.sameSourceAttempts < MAX_SAME_SOURCE_RETRIES) {
                    return retryOrStop(input, "transient network failure with no alternate route");
                }
                if (input.alternateChannelAvailable) {
                    return decision(Action.SWITCH_CHANNEL, 0, "no available backup candidate; continue bounded recovery on the next channel");
                }
                return retryOrStop(input, "network recovery without a available backup candidate");
            case SOURCE:
                if (input.alternateSourceAvailable) {
                    return decision(Action.SWITCH_SOURCE, 0, "switch to a available backup candidate");
                }
                if (input.alternateChannelAvailable) {
                    return decision(Action.SWITCH_CHANNEL, 0, "no available backup candidate; switch to the next channel");
                }
                return decision(Action.STOP, 0, "no available backup candidate or next channel is available");
            case DECODER:
            case ENGINE:
                if (input.alternateEngineAvailable && input.alternateEngineAttempts == 0) {
                    return decision(Action.SWITCH_ENGINE, 0, "try the independent playback engine once");
                }
                if (input.alternateSourceAvailable) {
                    return decision(Action.SWITCH_SOURCE, 0, "engine fallback exhausted; switch to a available backup candidate");
                }
                if (input.alternateChannelAvailable) {
                    return decision(Action.SWITCH_CHANNEL, 0, "engine and source recovery exhausted; switch to the next channel");
                }
                return decision(Action.STOP, 0, "engine, source, and channel recovery exhausted");
            case UNKNOWN:
            default:
                // Preserve the existing owner order: independent engine first,
                // then backup source, then the bounded next-channel path.
                if (input.alternateEngineAvailable && input.alternateEngineAttempts == 0) {
                    return decision(Action.SWITCH_ENGINE, 0, "unknown failure; try the independent playback engine");
                }
                if (input.alternateSourceAvailable) {
                    return decision(Action.SWITCH_SOURCE, 0, "unknown failure; use backup source");
                }
                if (input.alternateChannelAvailable) {
                    return decision(Action.SWITCH_CHANNEL, 0, "unknown failure; switch to the next channel");
                }
                return decision(Action.STOP, 0, "unknown failure recovery exhausted");
        }
    }

    private Decision retryOrStop(Input input, String reason) {
        if (!input.sameSourceRetrySupported) {
            if (input.alternateSourceAvailable) {
                return decision(Action.SWITCH_SOURCE, 0, reason + " same-source retry is unsupported; use backup source");
            }
            if (input.alternateChannelAvailable) {
                return decision(Action.SWITCH_CHANNEL, 0, reason + " same-source retry is unsupported; switch to the next channel");
            }
            return decision(Action.STOP, 0, reason + " same-source retry is not implemented by the playback owner");
        }
        if (input.sameSourceAttempts >= MAX_SAME_SOURCE_RETRIES) {
            if (input.alternateSourceAvailable) {
                return decision(Action.SWITCH_SOURCE, 0, reason + " retry budget exhausted; use backup source");
            }
            if (input.alternateChannelAvailable) {
                return decision(Action.SWITCH_CHANNEL, 0, reason + " retry budget exhausted; switch to the next channel");
            }
            return decision(Action.STOP, 0, reason + " retry budget exhausted");
        }
        return decision(Action.RETRY_SAME_SOURCE,
                backoffMs(input.sameSourceAttempts), reason + " with bounded backoff");
    }

    private static long backoffMs(int attempts) {
        long delay = BASE_BACKOFF_MS;
        for (int i = 0; i < attempts && delay < MAX_BACKOFF_MS; i++) {
            delay = Math.min(MAX_BACKOFF_MS, delay * 2L);
        }
        return delay;
    }

    private static Decision decision(Action action, long delayMs, String reason) {
        return new Decision(action, delayMs, reason);
    }
}
