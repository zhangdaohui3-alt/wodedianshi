package com.wodedianshi.tv;

import static org.junit.Assert.*;

import org.junit.Test;

public class LiveSourceReadyGateTest {
    @Test public void acceptsOnlyExactCurrentChannelCatalogueAndLifecycle() {
        LiveSourceReadyGate gate = new LiveSourceReadyGate();
        LiveSourceReadyGate.Request request =
                gate.begin("CCTV-1|stable-id", 100L, 7L, "https://a.example/live");

        assertTrue(gate.isCurrent(request, "CCTV-1|stable-id", 100L, 7L, "https://a.example/live"));
        assertFalse(gate.isCurrent(request, "CCTV-2|stable-id", 100L, 7L, "https://a.example/live"));
        assertFalse(gate.isCurrent(request, "CCTV-1|stable-id", 101L, 7L, "https://a.example/live"));
        assertFalse(gate.isCurrent(request, "CCTV-1|stable-id", 100L, 8L, "https://a.example/live"));
    }

    @Test public void newerTuneMakesOlderHydrationResultStale() {
        LiveSourceReadyGate gate = new LiveSourceReadyGate();
        LiveSourceReadyGate.Request first =
                gate.begin("CCTV-1|id", 100L, 2L, "https://a.example/live");
        LiveSourceReadyGate.Request second =
                gate.begin("CCTV-2|id", 100L, 2L, "https://b.example/live");

        assertFalse(gate.isCurrent(first, "CCTV-1|id", 100L, 2L, "https://a.example/live"));
        assertTrue(gate.isCurrent(second, "CCTV-2|id", 100L, 2L, "https://b.example/live"));
    }

    @Test public void invalidationRejectsLateCallbackAndCompletionIsOwnerChecked() {
        LiveSourceReadyGate gate = new LiveSourceReadyGate();
        LiveSourceReadyGate.Request request =
                gate.begin("CCTV-1|id", 100L, 2L, "");
        gate.invalidate();

        assertFalse(gate.hasPendingRequest());
        assertFalse(gate.isCurrent(request, "CCTV-1|id", 100L, 2L, ""));
        assertFalse(gate.complete(request));
    }

    @Test public void completionCannotClearANewerRequest() {
        LiveSourceReadyGate gate = new LiveSourceReadyGate();
        LiveSourceReadyGate.Request first =
                gate.begin("CCTV-1|id", 100L, 2L, "");
        LiveSourceReadyGate.Request second =
                gate.begin("CCTV-2|id", 100L, 2L, "");

        assertFalse(gate.complete(first));
        assertTrue(gate.isCurrent(second, "CCTV-2|id", 100L, 2L, "https://b.example/live"));
        assertTrue(gate.complete(second));
        assertFalse(gate.hasPendingRequest());
    }

    @Test public void rejectsHydrationWhenRequestedSourceUrlChanges() {
        LiveSourceReadyGate gate = new LiveSourceReadyGate();
        LiveSourceReadyGate.Request request =
                gate.begin("CCTV-1|stable-id", 100L, 7L, "https://a.example/live");

        assertTrue(gate.isCurrent(request, "CCTV-1|stable-id", 100L, 7L,
                "https://a.example/live"));
        assertFalse(gate.isCurrent(request, "CCTV-1|stable-id", 100L, 7L,
                "https://b.example/live"));
        assertFalse(gate.isCurrent(request, "CCTV-1|stable-id", 100L, 7L, ""));
    }

    @Test public void rejectsMissingIdentityOrInvalidCatalogueVersion() {
        LiveSourceReadyGate gate = new LiveSourceReadyGate();
        try {
            gate.begin("", 100L, 1L, "");
            fail("empty channel identity must be rejected");
        } catch (IllegalArgumentException expected) { }
        try {
            gate.begin("channel", 0L, 1L, "");
            fail("invalid catalogue version must be rejected");
        } catch (IllegalArgumentException expected) { }
    }
}
