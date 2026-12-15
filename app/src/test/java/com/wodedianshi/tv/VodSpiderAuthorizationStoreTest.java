package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderAuthorizationStoreTest {
    @Test public void denyIsTheDefaultAndCannotStartExecution() {
        assertFalse(VodSpiderAuthorizationStore.isAllowed(
                VodSpiderAuthorizationStore.Policy.DENY));
    }

    @Test public void onceAndAlwaysAreExplicitOptIns() {
        assertTrue(VodSpiderAuthorizationStore.isAllowed(
                VodSpiderAuthorizationStore.Policy.ONCE));
        assertTrue(VodSpiderAuthorizationStore.isAllowed(
                VodSpiderAuthorizationStore.Policy.ALWAYS));
    }
}
