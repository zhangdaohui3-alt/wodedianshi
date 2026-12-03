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
            @Override public String resolverId() { return id; }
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
        assertEquals(ReplayProviderResolverRegistry.Status.UNSUPPORTED_RESOLVER, r.attempts.get(1).status);
        try {
            r.attempts.add(null);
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

    @Test public void eligibleResolutionRoutesByResolverIdAndKeepsSourceIdentity() {
        final AtomicLong now = new AtomicLong(100_000L);
        final java.util.List<String> seenResolvers = new java.util.ArrayList<String>();
        final java.util.List<String> seenProviders = new java.util.ArrayList<String>();
        final java.util.List<String> seenIds = new java.util.ArrayList<String>();
        final java.util.List<Long> seenProgrammeStarts = new java.util.ArrayList<Long>();
        final java.util.List<Long> seenProgrammeEnds = new java.util.ArrayList<Long>();
        final java.util.List<Long> seenRequestStarts = new java.util.ArrayList<Long>();
        final java.util.List<Long> seenRequestEnds = new java.util.ArrayList<Long>();
        ReplayResolutionCoordinator c = coordinator(Arrays.asList(
                new ReplayProviderResolverRegistry.ProviderResolver() {
                    @Override public String resolverId() { return "resolver-a"; }
                    @Override public String resolve(ReplayRequestPolicy.Request request) {
                        seenResolvers.add("resolver-a");
                        seenProviders.add(request.providerId);
                        seenIds.add(request.programmeId);
                        seenProgrammeStarts.add(request.programmeStartMillis);
                        seenProgrammeEnds.add(request.programmeEndMillis);
                        seenRequestStarts.add(request.requestStartMillis);
                        seenRequestEnds.add(request.requestEndMillis);
                        return "";
                    }
                },
                new ReplayProviderResolverRegistry.ProviderResolver() {
                    @Override public String resolverId() { return "resolver-b"; }
                    @Override public String resolve(ReplayRequestPolicy.Request request) {
                        seenResolvers.add("resolver-b");
                        seenProviders.add(request.providerId);
                        seenIds.add(request.programmeId);
                        seenProgrammeStarts.add(request.programmeStartMillis);
                        seenProgrammeEnds.add(request.programmeEndMillis);
                        seenRequestStarts.add(request.requestStartMillis);
                        seenRequestEnds.add(request.requestEndMillis);
                        return "https://b.example/replay.m3u8";
                    }
                }), now);
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "cctv1", "新闻联播", 20_000L, 110_000L, "",
                "provider-a", "provider-a-row-17");
        EpgProgrammePolicy.Programme providerBRow = new EpgProgrammePolicy.Programme(
                "cctv1", "新闻联播", 20_000L, 110_000L, "",
                "provider-b", "provider-b-row-92");
        EpgProgrammePolicy.Programme merged = EpgProgrammePolicy.normalizeAndMerge(
                Arrays.asList(programme, providerBRow)).get(0);
        ReplayProgrammeEligibility.Eligible a = ReplayProgrammeEligibility.evaluate(
                merged, ReplayCapabilityPolicy.resolve("provider-a", "cctv1", "resolver-a", 30_000L, true),
                now.get()).eligible;
        ReplayProgrammeEligibility.Eligible b = ReplayProgrammeEligibility.evaluate(
                merged, ReplayCapabilityPolicy.resolve("provider-b", "cctv1", "resolver-b", 30_000L, true),
                now.get()).eligible;
        ReplayResolutionCoordinator.Result result = c.resolveEligible(Arrays.asList(a, b), Arrays.asList(
                candidate("provider-a", 1), candidate("provider-b", 2)),
                null, 3, 5_000L, null);
        assertEquals(ReplayResolutionCoordinator.Status.RESOLVED, result.status);
        assertEquals("provider-b", result.providerId);
        assertEquals(Arrays.asList("resolver-a", "resolver-b"), seenResolvers);
        assertEquals(Arrays.asList("provider-a", "provider-b"), seenProviders);
        assertEquals(Arrays.asList("provider-a-row-17", "provider-b-row-92"), seenIds);
        // Resolver receives original programme bounds and a separately clipped request window.
        assertEquals(Arrays.asList(20_000L, 20_000L), seenProgrammeStarts);
        assertEquals(Arrays.asList(110_000L, 110_000L), seenProgrammeEnds);
        assertEquals(Arrays.asList(70_000L, 70_000L), seenRequestStarts);
        assertEquals(Arrays.asList(100_000L, 100_000L), seenRequestEnds);
    }

    @Test public void eligibleResolutionSkipsProvidersWithoutExplicitCapability() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("provider-a", "https://a.example/replay.m3u8", null)), now);
        ReplayResolutionCoordinator.Result result = c.resolveEligible(
                Collections.<ReplayProgrammeEligibility.Eligible>emptyList(),
                Collections.singletonList(candidate("provider-a", 1)),
                null, 3, 5_000L, null);
        assertEquals(ReplayResolutionCoordinator.Status.NO_ELIGIBLE_PROVIDER, result.status);
        assertTrue(result.attempts.isEmpty());
    }

    @Test public void rejectsResolverResultWhenCancelledDuringResolution() {
        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("p1", "https://a.example/replay.m3u8", new Runnable() {
                    @Override public void run() { cancelled.set(true); }
                })), now);
        ReplayResolutionCoordinator.Result r = c.resolve("cctv1", "programme-1",
                80_000L, 95_000L, 60_000L,
                Collections.singletonList(candidate("p1", 1)), null, 3, 5_000L,
                new ReplayResolutionCoordinator.Cancellation() {
                    @Override public boolean isCancelled() { return cancelled.get(); }
                });
        assertEquals(ReplayResolutionCoordinator.Status.CANCELLED, r.status);
        assertFalse(r.isResolved());
        assertEquals("", r.endpoint);
        assertEquals(1, r.attempts.size());
    }

    @Test public void eligibleResolutionRejectsResolverResultWhenCancelledInFlight() {
        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("resolver-a", "https://a.example/replay.m3u8", new Runnable() {
                    @Override public void run() { cancelled.set(true); }
                })), now);
        EpgProgrammePolicy.Programme programme = new EpgProgrammePolicy.Programme(
                "cctv1", "新闻联播", 80_000L, 95_000L, "",
                "epg-source-a", "source-programme-7");
        ReplayProgrammeEligibility.Eligible eligible = ReplayProgrammeEligibility.evaluate(
                programme,
                ReplayCapabilityPolicy.resolve("epg-source-a", "cctv1",
                        "resolver-a", 60_000L, true),
                now.get()).eligible;
        ReplayResolutionCoordinator.Result r = c.resolveEligible(
                Collections.singletonList(eligible),
                Collections.singletonList(candidate("epg-source-a", 1)),
                null, 3, 5_000L,
                new ReplayResolutionCoordinator.Cancellation() {
                    @Override public boolean isCancelled() { return cancelled.get(); }
                });
        assertEquals(ReplayResolutionCoordinator.Status.CANCELLED, r.status);
        assertFalse(r.isResolved());
        assertEquals("", r.endpoint);
        assertEquals(1, r.attempts.size());
    }

    @Test public void rejectsMixedProgrammeRowsBeforeProviderResolution() {
        AtomicLong now = new AtomicLong(100_000L);
        final java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                new ReplayProviderResolverRegistry.ProviderResolver() {
                    @Override public String resolverId() { return "resolver-a"; }
                    @Override public String resolve(ReplayRequestPolicy.Request request) {
                        calls.incrementAndGet();
                        return "https://a.example/replay.m3u8";
                    }
                }), now);
        EpgProgrammePolicy.Programme first = new EpgProgrammePolicy.Programme(
                "cctv1", "新闻联播", 80_000L, 95_000L, "",
                "provider-a", "news-17");
        EpgProgrammePolicy.Programme different = new EpgProgrammePolicy.Programme(
                "cctv1", "天气预报", 80_000L, 95_000L, "",
                "provider-b", "weather-17");
        ReplayProgrammeEligibility.Eligible a = ReplayProgrammeEligibility.evaluate(
                first, ReplayCapabilityPolicy.resolve("provider-a", "cctv1",
                        "resolver-a", 60_000L, true), now.get()).eligible;
        ReplayProgrammeEligibility.Eligible b = ReplayProgrammeEligibility.evaluate(
                different, ReplayCapabilityPolicy.resolve("provider-b", "cctv1",
                        "resolver-a", 60_000L, true), now.get()).eligible;
        ReplayResolutionCoordinator.Result r = c.resolveEligible(Arrays.asList(a, b),
                Arrays.asList(candidate("provider-a", 1), candidate("provider-b", 2)),
                null, 3, 5_000L, null);
        assertEquals(ReplayResolutionCoordinator.Status.INVALID_INPUT, r.status);
        assertFalse(r.isResolved());
        assertEquals(0, calls.get());
    }

    @Test public void rejectsConflictingIdsForSameProviderAndProgramme() {
        AtomicLong now = new AtomicLong(100_000L);
        ReplayResolutionCoordinator c = coordinator(Collections.singletonList(
                resolver("resolver-a", "https://a.example/replay.m3u8", null)), now);
        EpgProgrammePolicy.Programme first = new EpgProgrammePolicy.Programme(
                "cctv1", "新闻联播", 80_000L, 95_000L, "",
                "provider-a", "news-17");
        EpgProgrammePolicy.Programme second = new EpgProgrammePolicy.Programme(
                "cctv1", "新闻联播", 80_000L, 95_000L, "",
                "provider-a", "news-18");
        ReplayProgrammeEligibility.Eligible a = ReplayProgrammeEligibility.evaluate(
                first, ReplayCapabilityPolicy.resolve("provider-a", "cctv1",
                        "resolver-a", 60_000L, true), now.get()).eligible;
        ReplayProgrammeEligibility.Eligible b = ReplayProgrammeEligibility.evaluate(
                second, ReplayCapabilityPolicy.resolve("provider-a", "cctv1",
                        "resolver-a", 60_000L, true), now.get()).eligible;
        ReplayResolutionCoordinator.Result r = c.resolveEligible(Arrays.asList(a, b),
                Collections.singletonList(candidate("provider-a", 1)),
                null, 3, 5_000L, null);
        assertEquals(ReplayResolutionCoordinator.Status.INVALID_INPUT, r.status);
        assertFalse(r.isResolved());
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
