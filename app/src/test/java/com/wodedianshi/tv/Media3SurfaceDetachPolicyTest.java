package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class Media3SurfaceDetachPolicyTest {
    @Test public void detachBelowConfiguredBudgetDoesNotQuarantine() {
        assertFalse(Media3SurfaceDetachPolicy.isUnconfirmed(
                Media3SurfaceDetachPolicy.DETACH_TIMEOUT_MS - 1L,
                Media3SurfaceDetachPolicy.DETACH_TIMEOUT_MS, false));
    }

    @Test public void detachAtConfiguredBudgetIsUnconfirmed() {
        assertTrue(Media3SurfaceDetachPolicy.isUnconfirmed(
                Media3SurfaceDetachPolicy.DETACH_TIMEOUT_MS,
                Media3SurfaceDetachPolicy.DETACH_TIMEOUT_MS, false));
    }

    @Test public void detachFailureIsUnconfirmedEvenWhenFast() {
        assertTrue(Media3SurfaceDetachPolicy.isUnconfirmed(
                5L, Media3SurfaceDetachPolicy.DETACH_TIMEOUT_MS, true));
    }
}
