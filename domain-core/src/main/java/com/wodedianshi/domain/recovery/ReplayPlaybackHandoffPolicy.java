package com.wodedianshi.domain.recovery;

/**
 * Pure decision policy for handing one playback owner from live TV to replay
 * and back. It owns no player, channel, URL, scheduler, or persistence state.
 *
 * <p>The app's existing playback owner supplies the phase and generation and
 * executes the returned action. A newer explicit tune always wins; stale
 * callbacks can never resurrect the channel captured by an older replay.</p>
 */
public final class ReplayPlaybackHandoffPolicy {
    public enum Phase {
        IDLE,
        WAITING_FOR_LIVE_PAUSE,
        WAITING_FOR_LIVE_RELEASE,
        RESOLVING_REPLAY,
        REPLAY_PLAYING,
        WAITING_FOR_REPLAY_RELEASE,
        RESTORING_LIVE,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    public enum Event {
        BEGIN_REPLAY,
        LIVE_PAUSED,
        DECODER_RELEASED,
        REPLAY_RESOLVED,
        REPLAY_FIRST_FRAME,
        END_REPLAY,
        REPLAY_FAILED,
        USER_TUNE,
        RELEASE_FAILED,
        LIVE_RESTORED
    }

    public enum Action {
        NONE,
        PAUSE_LIVE,
        RELEASE_ACTIVE_PLAYER,
        RESOLVE_REPLAY,
        START_REPLAY,
        RESTORE_ORIGINAL_LIVE,
        CANCEL_HANDOFF,
        QUARANTINE_DECODER,
        REJECT_STALE_EVENT
    }

    public static final class Input {
        public final Phase phase;
        public final Event event;
        public final long activeGeneration;
        public final long eventGeneration;
        public final boolean decoderReleaseConfirmed;
        public final boolean replayCandidateAvailable;

        public Input(Phase phase, Event event, long activeGeneration, long eventGeneration,
                     boolean decoderReleaseConfirmed, boolean replayCandidateAvailable) {
            if (phase == null || event == null || activeGeneration < 0 || eventGeneration < 0) {
                throw new IllegalArgumentException("phase, event and non-negative generations are required");
            }
            this.phase = phase;
            this.event = event;
            this.activeGeneration = activeGeneration;
            this.eventGeneration = eventGeneration;
            this.decoderReleaseConfirmed = decoderReleaseConfirmed;
            this.replayCandidateAvailable = replayCandidateAvailable;
        }
    }

    public static final class Decision {
        public final Phase nextPhase;
        public final Action action;
        public final String reason;

        private Decision(Phase nextPhase, Action action, String reason) {
            this.nextPhase = nextPhase;
            this.action = action;
            this.reason = reason;
        }
    }

    public Decision decide(Input input) {
        if (input == null) throw new IllegalArgumentException("input is required");

        // Only a strictly newer user intent may supersede replay. Equal-generation
        // events are not proof of a new tune and must not revoke the active handoff.
        // The playback owner advances its generation before dispatching USER_TUNE.
        if (input.event == Event.USER_TUNE) {
            if (input.eventGeneration <= input.activeGeneration) return stale(input);
            return decision(Phase.CANCELLED, Action.CANCEL_HANDOFF,
                    "new user tune supersedes replay and suppresses live restoration");
        }

        if (input.eventGeneration != input.activeGeneration) return stale(input);

        switch (input.event) {
            case BEGIN_REPLAY:
                if (input.phase != Phase.IDLE && input.phase != Phase.COMPLETED
                        && input.phase != Phase.CANCELLED && input.phase != Phase.FAILED) {
                    return decision(input.phase, Action.NONE, "a playback handoff is already active");
                }
                if (!input.replayCandidateAvailable) {
                    return decision(Phase.FAILED, Action.NONE, "no replay candidate is available");
                }
                return decision(Phase.WAITING_FOR_LIVE_PAUSE, Action.PAUSE_LIVE,
                        "pause live before releasing its playback owner");

            case LIVE_PAUSED:
                if (input.phase != Phase.WAITING_FOR_LIVE_PAUSE) return unexpected(input);
                return decision(Phase.WAITING_FOR_LIVE_RELEASE, Action.RELEASE_ACTIVE_PLAYER,
                        "live is paused; release its player before replay");

            case DECODER_RELEASED:
                if (!input.decoderReleaseConfirmed) {
                    return decision(Phase.FAILED, Action.QUARANTINE_DECODER,
                            "release callback is not confirmed; do not acquire another decoder");
                }
                if (input.phase == Phase.WAITING_FOR_LIVE_RELEASE) {
                    return decision(Phase.RESOLVING_REPLAY, Action.RESOLVE_REPLAY,
                            "live decoder is released; resolve the selected programme");
                }
                if (input.phase == Phase.WAITING_FOR_REPLAY_RELEASE) {
                    return decision(Phase.RESTORING_LIVE, Action.RESTORE_ORIGINAL_LIVE,
                            "replay decoder is released; restore the captured live channel");
                }
                return unexpected(input);

            case REPLAY_RESOLVED:
                if (input.phase != Phase.RESOLVING_REPLAY) return unexpected(input);
                // Re-check the release evidence at the point of decoder acquisition.
                // A phase transition alone is not proof that the previous engine is gone.
                if (!input.decoderReleaseConfirmed) {
                    return decision(Phase.FAILED, Action.QUARANTINE_DECODER,
                            "live decoder release is no longer confirmed; do not start replay");
                }
                if (!input.replayCandidateAvailable) {
                    return decision(Phase.WAITING_FOR_REPLAY_RELEASE, Action.RELEASE_ACTIVE_PLAYER,
                            "resolver returned no playable candidate; return through the release barrier");
                }
                return decision(Phase.REPLAY_PLAYING, Action.START_REPLAY,
                        "start replay only after the live decoder release barrier");

            case REPLAY_FIRST_FRAME:
                if (input.phase != Phase.REPLAY_PLAYING) return unexpected(input);
                return decision(Phase.REPLAY_PLAYING, Action.NONE,
                        "first frame confirmed; playback owner must still verify clock progress");

            case END_REPLAY:
                if (input.phase != Phase.REPLAY_PLAYING) return unexpected(input);
                return decision(Phase.WAITING_FOR_REPLAY_RELEASE, Action.RELEASE_ACTIVE_PLAYER,
                        "end replay; release it before restoring live");

            case REPLAY_FAILED:
                if (input.phase != Phase.REPLAY_PLAYING && input.phase != Phase.RESOLVING_REPLAY) {
                    return unexpected(input);
                }
                return decision(Phase.WAITING_FOR_REPLAY_RELEASE, Action.RELEASE_ACTIVE_PLAYER,
                        "failed replay; release any acquired replay resources before restoring live");

            case LIVE_RESTORED:
                if (input.phase != Phase.RESTORING_LIVE) return unexpected(input);
                return decision(Phase.COMPLETED, Action.NONE,
                        "original live channel restoration completed");

            case RELEASE_FAILED:
                if (input.phase != Phase.WAITING_FOR_LIVE_RELEASE
                        && input.phase != Phase.WAITING_FOR_REPLAY_RELEASE) return unexpected(input);
                return decision(Phase.FAILED, Action.QUARANTINE_DECODER,
                        "native release failed; isolate the decoder and do not start another engine");

            default:
                return unexpected(input);
        }
    }

    private Decision stale(Input input) {
        return decision(input.phase, Action.REJECT_STALE_EVENT,
                "callback generation does not own the active playback request");
    }

    private Decision unexpected(Input input) {
        return decision(input.phase, Action.NONE, "event is not valid in the current handoff phase");
    }

    private Decision decision(Phase phase, Action action, String reason) {
        return new Decision(phase, action, reason);
    }
}
