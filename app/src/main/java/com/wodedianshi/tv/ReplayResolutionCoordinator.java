package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import com.wodedianshi.tv.db.ReplayProviderCapabilityStore;

/**
 * Coordinates bounded replay resolution without owning a player or network thread.
 *
 * Call this from a background executor. Provider adapters must enforce their own
 * connect/read timeouts; the deadline here prevents a late result from being
 * accepted, but cannot preempt a synchronous provider implementation.
 */
public final class ReplayResolutionCoordinator {
    private static final long MAX_BUDGET_MILLIS = 120_000L;

    public interface Clock {
        long nowMillis();
    }

    public interface Cancellation {
        boolean isCancelled();
    }

    public enum Status {
        RESOLVED, INVALID_INPUT, NO_ELIGIBLE_PROVIDER,
        CANCELLED, DEADLINE_EXCEEDED, EXHAUSTED
    }

    public static final class Attempt {
        public final String providerId;
        public final ReplayProviderResolverRegistry.Status status;

        private Attempt(String providerId, ReplayProviderResolverRegistry.Status status) {
            this.providerId = providerId;
            this.status = status;
        }
    }

    public static final class Result {
        public final Status status;
        public final String providerId;
        public final String endpoint;
        public final List<Attempt> attempts;

        private Result(Status status, String providerId, String endpoint, List<Attempt> attempts) {
            this.status = status;
            this.providerId = providerId;
            this.endpoint = endpoint;
            this.attempts = Collections.unmodifiableList(new ArrayList<Attempt>(attempts));
        }

        public boolean isResolved() { return status == Status.RESOLVED; }
    }

    private final ReplayProviderResolverRegistry registry;
    private final Clock clock;

    public ReplayResolutionCoordinator(ReplayProviderResolverRegistry registry, Clock clock) {
        if (registry == null || clock == null) throw new IllegalArgumentException("registry and clock are required");
        this.registry = registry;
        this.clock = clock;
    }

    /**
     * Resolver-only compatibility path: candidate IDs are interpreted as resolver IDs.
     * When EPG provider IDs differ from resolver IDs, callers must use resolveEligible().
     */
    public Result resolve(String channelId, String programmeId,
                          long programmeStartMillis, long programmeEndMillis,
                          long retentionMillis,
                          List<ReplayProviderFailoverPlan.Candidate> candidates,
                          Set<String> alreadyAttempted, int maxAttempts,
                          long budgetMillis, Cancellation cancellation) {
        if (clock.nowMillis() <= 0L || retentionMillis <= 0L
                || budgetMillis <= 0L || budgetMillis > MAX_BUDGET_MILLIS
                || clean(channelId).isEmpty() || clean(programmeId).isEmpty()
                || programmeStartMillis <= 0L || programmeEndMillis <= programmeStartMillis) {
            return result(Status.INVALID_INPUT, "", "", Collections.<Attempt>emptyList());
        }

        final long deadline = saturatingAdd(clock.nowMillis(), budgetMillis);
        ReplayProviderFailoverPlan.Plan plan = ReplayProviderFailoverPlan.create(
                candidates, clock.nowMillis(), alreadyAttempted, maxAttempts);
        if (plan.isEmpty()) {
            return result(Status.NO_ELIGIBLE_PROVIDER, "", "", Collections.<Attempt>emptyList());
        }

        List<Attempt> attempts = new ArrayList<Attempt>();
        for (String providerId : plan.providerIds) {
            if (isCancelled(cancellation)) {
                return result(Status.CANCELLED, "", "", attempts);
            }
            if (clock.nowMillis() >= deadline) {
                return result(Status.DEADLINE_EXCEEDED, "", "", attempts);
            }

            ReplayRequestPolicy.Request request = ReplayRequestPolicy.create(
                    providerId, channelId, programmeId, programmeStartMillis,
                    programmeEndMillis, clock.nowMillis(), retentionMillis);
            if (!request.isReady()) {
                // Invalid programme windows are global to this request, not a reason
                // to try another provider with the same invalid programme metadata.
                return result(Status.INVALID_INPUT, providerId, "", attempts);
            }

            ReplayProviderResolverRegistry.Result resolved = registry.resolve(request);
            if (clock.nowMillis() >= deadline) {
                return result(Status.DEADLINE_EXCEEDED, "", "", attempts);
            }
            attempts.add(new Attempt(providerId, resolved.status));
            // A synchronous resolver may finish after the caller has switched
            // programmes or cancelled the request. Never publish its late URL.
            if (isCancelled(cancellation)) {
                return result(Status.CANCELLED, "", "", attempts);
            }
            if (resolved.isResolved()) {
                return result(Status.RESOLVED, providerId, resolved.endpoint, attempts);
            }
        }
        if (isCancelled(cancellation)) return result(Status.CANCELLED, "", "", attempts);
        if (clock.nowMillis() >= deadline) return result(Status.DEADLINE_EXCEEDED, "", "", attempts);
        return result(Status.EXHAUSTED, "", "", attempts);
    }

    /**
     * Runtime entry from persisted EPG programme identity and explicit Room capability.
     * Provider IDs select EPG identities/failover; resolver IDs select URL adapters.
     */
    public Result resolveProgramme(EpgProgrammePolicy.Programme programme,
            ReplayProviderCapabilityStore capabilityStore, Set<String> alreadyAttempted,
            int maxAttempts, long budgetMillis, Cancellation cancellation) {
        if (programme == null || capabilityStore == null
                || clean(programme.channelId).isEmpty()) {
            return result(Status.INVALID_INPUT, "", "", Collections.<Attempt>emptyList());
        }
        long now = clock.nowMillis();
        if (now <= 0L) {
            return result(Status.INVALID_INPUT, "", "", Collections.<Attempt>emptyList());
        }
        List<ReplayProgrammeEligibility.Eligible> eligible =
                capabilityStore.getEligibleForProgramme(programme, now);
        List<ReplayProviderFailoverPlan.Candidate> candidates =
                capabilityStore.getFailoverCandidates(programme.channelId);
        return resolveEligible(eligible, candidates, alreadyAttempted,
                maxAttempts, budgetMillis, cancellation);
    }

    /**
     * Resolves using provider-specific EPG programme identities and eligibility.
     * The caller evaluates capabilities against the selected programme and passes
     * only successful eligibility records; each provider receives its own programme ID.
     */
    public Result resolveEligible(List<ReplayProgrammeEligibility.Eligible> eligibleProviders,
                          List<ReplayProviderFailoverPlan.Candidate> candidates,
                          Set<String> alreadyAttempted, int maxAttempts,
                          long budgetMillis, Cancellation cancellation) {
        if (clock.nowMillis() <= 0L || budgetMillis <= 0L || budgetMillis > MAX_BUDGET_MILLIS) {
            return result(Status.INVALID_INPUT, "", "", Collections.<Attempt>emptyList());
        }
        final long deadline = saturatingAdd(clock.nowMillis(), budgetMillis);
        java.util.Map<String, ReplayProgrammeEligibility.Eligible> eligibleByProvider =
                new java.util.LinkedHashMap<String, ReplayProgrammeEligibility.Eligible>();
        String expectedProgrammeIdentity = "";
        if (eligibleProviders != null) {
            for (ReplayProgrammeEligibility.Eligible eligible : eligibleProviders) {
                if (eligible == null || clean(eligible.providerId).isEmpty()
                        || clean(eligible.programmeId).isEmpty()
                        || clean(eligible.programmeIdentity).isEmpty()) continue;
                if (expectedProgrammeIdentity.isEmpty()) {
                    expectedProgrammeIdentity = eligible.programmeIdentity;
                } else if (!expectedProgrammeIdentity.equals(eligible.programmeIdentity)) {
                    // Fail closed: failover providers must resolve the same
                    // canonical programme, never a neighbouring EPG row.
                    return result(Status.INVALID_INPUT, "", "", Collections.<Attempt>emptyList());
                }
                ReplayProgrammeEligibility.Eligible previous = eligibleByProvider.get(eligible.providerId);
                if (previous == null) {
                    eligibleByProvider.put(eligible.providerId, eligible);
                } else if (!previous.programmeId.equals(eligible.programmeId)) {
                    // A provider may contribute only one unambiguous ID for
                    // this canonical programme; conflicting IDs are not guessed.
                    return result(Status.INVALID_INPUT, eligible.providerId, "",
                            Collections.<Attempt>emptyList());
                }
            }
        }
        List<ReplayProviderFailoverPlan.Candidate> eligibleCandidates =
                new ArrayList<ReplayProviderFailoverPlan.Candidate>();
        if (candidates != null) {
            for (ReplayProviderFailoverPlan.Candidate candidate : candidates) {
                if (candidate != null && eligibleByProvider.containsKey(candidate.providerId)
                        && candidate.enabled) eligibleCandidates.add(candidate);
            }
        }
        ReplayProviderFailoverPlan.Plan plan = ReplayProviderFailoverPlan.create(
                eligibleCandidates, clock.nowMillis(), alreadyAttempted, maxAttempts);
        if (plan.isEmpty()) {
            return result(Status.NO_ELIGIBLE_PROVIDER, "", "", Collections.<Attempt>emptyList());
        }
        List<Attempt> attempts = new ArrayList<Attempt>();
        for (String providerId : plan.providerIds) {
            if (isCancelled(cancellation)) return result(Status.CANCELLED, "", "", attempts);
            long now = clock.nowMillis();
            if (now >= deadline) return result(Status.DEADLINE_EXCEEDED, "", "", attempts);
            ReplayProgrammeEligibility.Eligible eligible = eligibleByProvider.get(providerId);
            // The EPG source identifies the programme row and failover candidate;
            // the resolver ID selects the independently configured URL adapter.
            ReplayRequestPolicy.Request request = ReplayRequestPolicy.create(
                    eligible.providerId, eligible.resolverId, eligible.channelId,
                    eligible.programmeId, eligible.programmeStartMillis,
                    eligible.programmeEndMillis, now, eligible.retentionMillis);
            if (!request.isReady()) {
                return result(Status.INVALID_INPUT, providerId, "", attempts);
            }
            ReplayProviderResolverRegistry.Result resolved = registry.resolve(request);
            if (clock.nowMillis() >= deadline) {
                return result(Status.DEADLINE_EXCEEDED, "", "", attempts);
            }
            attempts.add(new Attempt(providerId, resolved.status));
            // Re-check after the resolver returns: cancellation can happen while
            // its network/parser work is in flight. The endpoint is stale then.
            if (isCancelled(cancellation)) {
                return result(Status.CANCELLED, "", "", attempts);
            }
            if (resolved.isResolved()) return result(Status.RESOLVED, providerId, resolved.endpoint, attempts);
        }
        if (isCancelled(cancellation)) return result(Status.CANCELLED, "", "", attempts);
        if (clock.nowMillis() >= deadline) return result(Status.DEADLINE_EXCEEDED, "", "", attempts);
        return result(Status.EXHAUSTED, "", "", attempts);
    }

    private static boolean isCancelled(Cancellation cancellation) {
        return cancellation != null && cancellation.isCancelled();
    }

    private static Result result(Status status, String providerId, String endpoint, List<Attempt> attempts) {
        return new Result(status, clean(providerId), clean(endpoint), attempts);
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }

    private static long saturatingAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }
}
