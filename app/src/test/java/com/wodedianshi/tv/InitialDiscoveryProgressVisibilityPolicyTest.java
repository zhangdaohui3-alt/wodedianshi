package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InitialDiscoveryProgressVisibilityPolicyTest {
    @Test public void hidesProgressUntilDurableStartupRestoreCompletes() {
        assertFalse(InitialDiscoveryProgressVisibilityPolicy.shouldShow(false, 0L, false));
        assertFalse(InitialDiscoveryProgressVisibilityPolicy.shouldShow(false, 123L, false));
    }

    @Test public void showsProgressForAnIncompleteFirstBuildAfterRestore() {
        assertTrue(InitialDiscoveryProgressVisibilityPolicy.shouldShow(true, 0L, false));
        assertTrue(InitialDiscoveryProgressVisibilityPolicy.shouldShow(true, 0L, true));
    }

    @Test public void keepsCompletedBuildHiddenAfterRestore() {
        assertFalse(InitialDiscoveryProgressVisibilityPolicy.shouldShow(true, 123L, false));
    }

    @Test public void keepsCompletedBuildHiddenWhileFinalCatalogueReloadIsPending() {
        assertFalse(InitialDiscoveryProgressVisibilityPolicy.shouldShow(true, 123L, true));
    }
}
