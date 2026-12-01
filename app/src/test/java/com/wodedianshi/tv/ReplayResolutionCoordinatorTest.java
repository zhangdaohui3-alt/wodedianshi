package com.wodedianshi.tv;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public class ReplayResolutionCoordinatorTest {
    private static ReplayProviderFailoverPlan.Candidate candidate(String id, int priority) {
        return new ReplayProviderFailoverPlan.Candidate(id, priority, true, 0L);
    }

    private static ReplayProviderResolverRegistry.ProviderResolver resolver(
            final String id, final String endpoint, final Runnable beforeReturn) {
        return new ReplayProviderResolverRegistry.ProviderResolver() {
            @Override public String providerId() { return id; }
            @Override public String resolve(ReplayRequestPolicy.Request request) {
                if (beforeReturn != null) beforeReturn.run();
                return endpoint;
            }
        };
    }

    private static ReplayResolutionCoordinator coordinator(
            List<ReplayProviderResolverRegistry.ProviderResolver> providers, final AtomicLong now) {
        return new ReplayResolutionCoordinator(
                new ReplayProviderResolverRegistry(providers),
                new ReplayResolutionCoordinator.Clock() {
                    @Override public long nowMillis() { return now.get(); }
                });
    }

    private ReplayResolutionCoordinator.Result run(ReplayResolutionCoordinator c,
            List<ReplayProviderFailoverPlan.Candidate> candidates) {
        return c.resolve("cctv1", "programme-1", 80_000L, 95_000L, 60_000L,
                candidates, null, 3, 5_000L, null);
    }

    @Test public void triesProvidersByPriorityAndStopsAtFirstValidEndpoint() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Arrays.asList(
                resolver("slow", "", null),
                resolver("fast", "https://cdn.example/replay.m3u8?token=abc", null)), now);
        ReplayResolutionCoordinator.Result r = run(c, Arrays.asList(
                candidate("slow", 10), candidate("fast", 1)));
        assertEquals(ReplayResolutionCoordinator.Status.RESOLVED, r.status);
        assertEquals("fast", r.providerId);
        assertEquals("https://cdn.example/replay.m3u8?token=abc", r.endpoint);
        assertEquals(1, r.attempts.size());
        assertEquals("fast", r.attempts.get(0).providerId);
    }

    @Test public void recordsFailuresAndStopsAfterFinitePlan() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("p1", "file:///private/replay", null)), now);
        ReplayResolutionCoordinator.Result r = run(c, Arrays.asList(
                candidate("p1", 1), candidate("unregistered", 2)));
        assertEquals(ReplayResolutionCoordinator.Status.EXHAUSTED, r.status);
        assertEquals(2, r.attempts.size());
        assertEquals(ReplayProviderResolverRegistry.Status.INVALID_ENDPOINT, r.attempts.get(0).status);
        assertEquals(ReplayProviderResolverRegistry.Status.UNSUPPORTED_PROVIDER, r.attempts.get(1).status);
        try {
            r.attempts.add(new ReplayResolutionCoordinator.Attempt("x",
                    ReplayProviderResolverRegistry.Status.PROVIDER_FAILURE));
            fail("attempt trace must be immutable");
        } catch (UnsupportedOperationException expected) { }
    }

    @Test public void returnsNoEligibleProviderWithoutCallingResolver() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayProviderResolverRegistry.ProviderResolver never = resolver("p1", "https://a.example/x", null);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(never), now);
        ReplayResolutionCoordinator.Result r = run(c, Collections.<ReplayProviderFailoverPlan.Candidate>emptyList());
        assertEquals(ReplayResolutionCoordinator.Status.NO_ELIGIBLE_PROVIDER, r.status);
        assertTrue(r.attempts.isEmpty());
    }

    @Test public void observesCancellationBeforeFirstAttempt() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("p1", "https://a.example/x", null)), now);
        ReplayResolutionCoordinator.Result r = c.resolve("cctv1", "programme-1", 80_000L,
                95_000L, 60_000L, Collections.singletonList(candidate("p1", 1)),
                null, 3, 5_000L, new ReplayResolutionCoordinator.Cancellation() {
                    @Override public boolean isCancelled() { return true; }
                });
        assertEquals(ReplayResolutionCoordinator.Status.CANCELLED, r.status);
        assertTrue(r.attempts.isEmpty());
    }

    @Test public void rejectsResultThatReturnsAfterDeadline() {
        final AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("p1", "https://a.example/x", new Runnable() {
                    @Override public void run() { now.set(106_000L); }
                })), now);
        ReplayResolutionCoordinator.Result r = c.resolve("cctv1", "programme-1", 80_000L,
                95_000L, 60_000L, Collections.singletonList(candidate("p1", 1)),
                null, 3, 5_000L, null);
        assertEquals(ReplayResolutionCoordinator.Status.DEADLINE_EXCEEDED, r.status);
        assertFalse(r.isResolved());
        assertEquals("", r.endpoint);
    }

    @Test public void rejectsInvalidProgrammeBeforeProviderDispatch() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("p1", "https://a.example/x", null)), now);
        ReplayResolutionCoordinator.Result r = c.resolve("cctv1", "programme-1", 110_000L,
                120_000L, 60_000L, Collections.singletonList(candidate("p1", 1)),
                null, 3, 5_000L, null);
        assertEquals(ReplayResolutionCoordinator.Status.INVALID_INPUT, r.status);
        assertTrue(r.attempts.isEmpty());
    }

    @Test public void rejectsUnboundedBudget() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.<ReplayProviderResolverRegistry.ProviderResolver>emptyList(), now);
        ReplayResolutionCoordinator.Result r = c.resolve("cctv1", "programme-1", 80_000L,
                95_000L, 60_000L, Collections.singletonList(candidate("p1", 1)),
                null, 3, 120_001L, null);
        assertEquals(ReplayResolutionCoordinator.Status.INVALID_INPUT, r.status);
    }
}
