package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class Media3SurfaceDetachPolicyTest {
    @Test public void detachBelowBudgetDoesNotQuarantine() {
        assertFalse(Media3SurfaceDetachPolicy.isUnconfirmed(1999L, 2000L, false));
    }

    @Test public void detachAtBudgetIsUnconfirmed() {
        assertTrue(Media3SurfaceDetachPolicy.isUnconfirmed(2000L, 2000L, false));
    }

    @Test public void detachFailureIsUnconfirmedEvenWhenFast() {
        assertTrue(Media3SurfaceDetachPolicy.isUnconfirmed(5L, 2000L, true));
    }
}
