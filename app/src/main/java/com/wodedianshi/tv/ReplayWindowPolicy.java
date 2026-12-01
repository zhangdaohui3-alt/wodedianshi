package com.wodedianshi.tv;

/**
 * Pure time-window policy for programme catch-up.
 *
 * This policy only answers whether a programme interval overlaps the channel's
 * declared replay-retention window. It does not claim that a provider has a
 * working replay URL; endpoint discovery and playback validation belong to a
 * separate replay resolver and the shared playback coordinator.
 */
public final class ReplayWindowPolicy {
    private ReplayWindowPolicy() {}

    public enum Status {
        AVAILABLE,
        CHANNEL_REPLAY_DISABLED,
        INVALID_TIME_WINDOW,
        INVALID_RETENTION,
        PROGRAMME_NOT_STARTED,
        OUTSIDE_RETENTION
    }

    public static final class Window {
        public final Status status;
        public final long startMillis;
        public final long endMillis;

        private Window(Status status, long startMillis, long endMillis) {
            this.status = status;
            this.startMillis = startMillis;
            this.endMillis = endMillis;
        }

        public boolean isAvailable() {
            return status == Status.AVAILABLE && endMillis > startMillis;
        }
    }

    /**
     * Resolve the actually replayable portion of a programme.
     *
     * A programme that began before the retention cutoff is clipped to that
     * cutoff instead of being rejected wholesale. A currently running
     * programme is clipped at nowMillis. The returned interval is half-open:
     * [startMillis, endMillis).
     */
    public static Window resolve(long nowMillis, long programmeStartMillis,
            long programmeEndMillis, long retentionMillis, boolean channelReplayEnabled) {
        if (!channelReplayEnabled) {
            return unavailable(Status.CHANNEL_REPLAY_DISABLED);
        }
        if (nowMillis < 0 || programmeStartMillis < 0
                || programmeEndMillis <= programmeStartMillis) {
            return unavailable(Status.INVALID_TIME_WINDOW);
        }
        if (retentionMillis <= 0) {
            return unavailable(Status.INVALID_RETENTION);
        }
        if (programmeStartMillis >= nowMillis) {
            return unavailable(Status.PROGRAMME_NOT_STARTED);
        }

        long cutoff = subtractSaturated(nowMillis, retentionMillis);
        long replayStart = Math.max(programmeStartMillis, cutoff);
        long replayEnd = Math.min(programmeEndMillis, nowMillis);
        if (replayEnd <= replayStart) {
            return unavailable(Status.OUTSIDE_RETENTION);
        }
        return new Window(Status.AVAILABLE, replayStart, replayEnd);
    }

    private static Window unavailable(Status status) {
        return new Window(status, 0L, 0L);
    }

    private static long subtractSaturated(long value, long amount) {
        if (amount > 0 && value < Long.MIN_VALUE + amount) return Long.MIN_VALUE;
        return value - amount;
    }
}
