package com.wodedianshi.domain.core.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class ModuleRecoveryPolicyTest {
    @Test public void transientFailureUsesBoundedBackoff() {
        ModuleRecoveryPolicy.Decision first = ModuleRecoveryPolicy.decide(input(
                ModuleRecoveryPolicy.FailureKind.TRANSIENT_IO, 0, false, false, false));
        ModuleRecoveryPolicy.Decision third = ModuleRecoveryPolicy.decide(input(
                ModuleRecoveryPolicy.FailureKind.TRANSIENT_IO, 2, false, false, false));
        assertEquals(ModuleRecoveryPolicy.Action.RETRY_WITH_BACKOFF, first.action);
        assertEquals(5_000L, first.delayMs);
        assertEquals(20_000L, third.delayMs);
    }

    @Test public void exhaustedBudgetEntersSafeMode() {
        ModuleRecoveryPolicy.Decision decision = ModuleRecoveryPolicy.decide(input(
                ModuleRecoveryPolicy.FailureKind.CORRUPT_STATE, 3, false, false, false));
        assertEquals(ModuleRecoveryPolicy.Action.ENTER_SAFE_MODE, decision.action);
        assertFalse(decision.automatic);
    }

    @Test public void backgroundRepairYieldsToPlayback() {
        ModuleRecoveryPolicy.Decision decision = ModuleRecoveryPolicy.decide(input(
                ModuleRecoveryPolicy.FailureKind.RESOURCE_EXHAUSTION, 0, true, true, false));
        assertEquals(ModuleRecoveryPolicy.Action.NO_ACTION, decision.action);
        assertTrue(decision.automatic);
    }

    @Test public void securityFailureNeverRetriesAutomatically() {
        ModuleRecoveryPolicy.Decision decision = ModuleRecoveryPolicy.decide(input(
                ModuleRecoveryPolicy.FailureKind.SECURITY_VIOLATION, 0, false, false, false));
        assertEquals(ModuleRecoveryPolicy.Action.DISABLE_MODULE, decision.action);
        assertFalse(decision.automatic);
    }

    @Test public void invariantFailureRollsBackInsteadOfRebuildingBlindly() {
        ModuleRecoveryPolicy.Decision decision = ModuleRecoveryPolicy.decide(input(
                ModuleRecoveryPolicy.FailureKind.INVARIANT_VIOLATION, 0, false, false, false));
        assertEquals(ModuleRecoveryPolicy.Action.ROLLBACK_LAST_CHANGE, decision.action);
    }

    @Test public void cooldownPreventsRetryStorm() {
        ModuleRecoveryPolicy.Decision decision = ModuleRecoveryPolicy.decide(
                new ModuleRecoveryPolicy.Input(ModuleRecoveryPolicy.FailureKind.TRANSIENT_IO,
                        1, 10_000L, 40_000L, false, true, false, false));
        assertEquals(ModuleRecoveryPolicy.Action.NO_ACTION, decision.action);
        assertEquals(30_000L, decision.delayMs);
    }

    private static ModuleRecoveryPolicy.Input input(ModuleRecoveryPolicy.FailureKind kind,
            int attempts, boolean playback, boolean background, boolean safeMode) {
        return new ModuleRecoveryPolicy.Input(kind, attempts, 100_000L, 0L,
                playback, background, safeMode, false);
    }
}
