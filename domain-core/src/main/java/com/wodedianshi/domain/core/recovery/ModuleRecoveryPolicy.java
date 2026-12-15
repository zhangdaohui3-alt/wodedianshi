package com.wodedianshi.domain.core.recovery;

/**
 * Pure decision policy for bounded, module-scoped self-repair.
 * No Android, storage, network, or player dependencies belong in this class.
 */
public final class ModuleRecoveryPolicy {
    public enum FailureKind {
        TRANSIENT_IO,
        DEPENDENCY_UNAVAILABLE,
        STALE_CACHE,
        CORRUPT_STATE,
        INVARIANT_VIOLATION,
        SECURITY_VIOLATION,
        RESOURCE_EXHAUSTION,
        UNKNOWN
    }

    public enum Action {
        RETRY_WITH_BACKOFF,
        REBUILD_DERIVED_CACHE,
        RECREATE_COMPONENT,
        ENTER_SAFE_MODE,
        ROLLBACK_LAST_CHANGE,
        DISABLE_MODULE,
        REQUIRE_USER_ACTION,
        NO_ACTION
    }

    public static final int MAX_AUTOMATIC_ATTEMPTS = 3;
    public static final long BASE_BACKOFF_MS = 5_000L;
    public static final long MAX_BACKOFF_MS = 15L * 60L * 1000L;
    public static final long MODULE_COOLDOWN_MS = 30L * 60L * 1000L;

    private ModuleRecoveryPolicy() {}

    public static Decision decide(Input input) {
        if (input == null || input.failureKind == null) return Decision.noAction();
        if (input.securityCritical || input.failureKind == FailureKind.SECURITY_VIOLATION)
            return new Decision(Action.DISABLE_MODULE, 0L, false, "security boundary violated");
        if (input.failureKind == FailureKind.INVARIANT_VIOLATION)
            return new Decision(Action.ROLLBACK_LAST_CHANGE, 0L, false,
                    "state invariant failed; preserve last known-good state");
        if (input.safeMode)
            return new Decision(Action.REQUIRE_USER_ACTION, 0L, false,
                    "module already in safe mode");
        if (input.playbackActive && input.backgroundRepair)
            return new Decision(Action.NO_ACTION, 0L, true,
                    "defer background repair while playback owns resources");
        if (input.cooldownUntilMs > input.nowMs)
            return new Decision(Action.NO_ACTION, input.cooldownUntilMs - input.nowMs,
                    true, "module circuit is cooling down");
        if (input.attempts >= MAX_AUTOMATIC_ATTEMPTS)
            return new Decision(Action.ENTER_SAFE_MODE, MODULE_COOLDOWN_MS, false,
                    "automatic repair budget exhausted");

        switch (input.failureKind) {
            case STALE_CACHE:
            case CORRUPT_STATE:
                return new Decision(Action.REBUILD_DERIVED_CACHE, backoff(input.attempts),
                        true, "rebuild derived data from last known-good source");
            case DEPENDENCY_UNAVAILABLE:
            case TRANSIENT_IO:
                return new Decision(Action.RETRY_WITH_BACKOFF, backoff(input.attempts),
                        true, "bounded retry; do not erase valid user data");
            case RESOURCE_EXHAUSTION:
                return new Decision(Action.RECREATE_COMPONENT, backoff(input.attempts),
                        true, "recreate only the failed module after releasing owned resources");
            case UNKNOWN:
            default:
                return new Decision(Action.REQUIRE_USER_ACTION, 0L, false,
                        "failure is not classified as safely auto-repairable");
        }
    }

    private static long backoff(int attempts) {
        int exponent = Math.max(0, Math.min(attempts, 8));
        long delay = BASE_BACKOFF_MS * (1L << exponent);
        return Math.min(delay, MAX_BACKOFF_MS);
    }

    public static final class Input {
        public final FailureKind failureKind;
        public final int attempts;
        public final long nowMs;
        public final long cooldownUntilMs;
        public final boolean playbackActive;
        public final boolean backgroundRepair;
        public final boolean safeMode;
        public final boolean securityCritical;

        public Input(FailureKind failureKind, int attempts, long nowMs, long cooldownUntilMs,
                     boolean playbackActive, boolean backgroundRepair, boolean safeMode,
                     boolean securityCritical) {
            this.failureKind = failureKind;
            this.attempts = Math.max(0, attempts);
            this.nowMs = Math.max(0L, nowMs);
            this.cooldownUntilMs = Math.max(0L, cooldownUntilMs);
            this.playbackActive = playbackActive;
            this.backgroundRepair = backgroundRepair;
            this.safeMode = safeMode;
            this.securityCritical = securityCritical;
        }
    }

    public static final class Decision {
        public final Action action;
        public final long delayMs;
        public final boolean automatic;
        public final String reason;

        private Decision(Action action, long delayMs, boolean automatic, String reason) {
            this.action = action;
            this.delayMs = Math.max(0L, delayMs);
            this.automatic = automatic;
            this.reason = reason;
        }

        private static Decision noAction() {
            return new Decision(Action.NO_ACTION, 0L, false, "invalid recovery input");
        }
    }
}
