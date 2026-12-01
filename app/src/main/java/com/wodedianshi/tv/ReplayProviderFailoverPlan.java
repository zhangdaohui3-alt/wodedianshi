package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Builds a finite, deterministic replay-provider failover plan.
 * Lower priority values are attempted first; original order breaks ties.
 */
public final class ReplayProviderFailoverPlan {
    private ReplayProviderFailoverPlan() {}
    public static final int DEFAULT_MAX_ATTEMPTS = 3;
    public static final int MAX_ATTEMPTS = 8;

    public static final class Candidate {
        public final String providerId;
        public final int priority;
        public final boolean enabled;
        public final long cooldownUntilMillis;
        public Candidate(String providerId, int priority, boolean enabled, long cooldownUntilMillis) {
            this.providerId = clean(providerId);
            this.priority = priority;
            this.enabled = enabled;
            this.cooldownUntilMillis = Math.max(0L, cooldownUntilMillis);
        }
    }

    public static final class Plan {
        public final List<String> providerIds;
        public final int skippedDisabled;
        public final int skippedCoolingDown;
        public final int skippedDuplicate;
        public final int skippedInvalid;
        private Plan(List<String> ids, int disabled, int cooling, int duplicate, int invalid) {
            providerIds = Collections.unmodifiableList(ids);
            skippedDisabled = disabled;
            skippedCoolingDown = cooling;
            skippedDuplicate = duplicate;
            skippedInvalid = invalid;
        }
        public boolean isEmpty() { return providerIds.isEmpty(); }
    }

    public static Plan create(List<Candidate> candidates, long nowMillis,
                              Set<String> alreadyAttempted, int requestedMaxAttempts) {
        int limit = requestedMaxAttempts <= 0 ? DEFAULT_MAX_ATTEMPTS
                : Math.min(requestedMaxAttempts, MAX_ATTEMPTS);
        List<Indexed> eligible = new ArrayList<Indexed>();
        Set<String> seen = new HashSet<String>();
        Set<String> attempted = new HashSet<String>();
        if (alreadyAttempted != null) {
            for (String id : alreadyAttempted) {
                String key = clean(id);
                if (!key.isEmpty()) attempted.add(key);
            }
        }
        int disabled = 0, cooling = 0, duplicate = 0, invalid = 0;
        if (candidates != null) {
            for (int i = 0; i < candidates.size(); i++) {
                Candidate candidate = candidates.get(i);
                if (candidate == null || candidate.providerId.isEmpty()) { invalid++; continue; }
                String id = candidate.providerId;
                if (!seen.add(id)) { duplicate++; continue; }
                if (!candidate.enabled) { disabled++; continue; }
                if (candidate.cooldownUntilMillis > nowMillis) { cooling++; continue; }
                if (attempted.contains(id)) continue;
                eligible.add(new Indexed(candidate, i));
            }
        }
        Collections.sort(eligible, new Comparator<Indexed>() {
            @Override public int compare(Indexed a, Indexed b) {
                int byPriority = Integer.compare(a.candidate.priority, b.candidate.priority);
                return byPriority != 0 ? byPriority : Integer.compare(a.index, b.index);
            }
        });
        List<String> ids = new ArrayList<String>();
        for (Indexed item : eligible) {
            if (ids.size() >= limit) break;
            ids.add(item.candidate.providerId);
        }
        return new Plan(ids, disabled, cooling, duplicate, invalid);
    }

    private static final class Indexed {
        final Candidate candidate; final int index;
        Indexed(Candidate candidate, int index) { this.candidate = candidate; this.index = index; }
    }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
