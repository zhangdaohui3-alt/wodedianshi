package com.wodedianshi.tv.core.playback;

import com.wodedianshi.tv.core.domain.StreamSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Finite, per-session source failover plan.
 * Each candidate can be attempted at most once; exhausting the plan is terminal until reset.
 */
public final class SourceFailoverPlan {
    private final List<StreamSource> candidates;
    private final Set<String> attemptedIds = new HashSet<>();
    private int cursor;

    public SourceFailoverPlan(List<StreamSource> orderedCandidates) {
        Objects.requireNonNull(orderedCandidates, "candidates");
        List<StreamSource> copy = new ArrayList<>(orderedCandidates);
        for (StreamSource source : copy) Objects.requireNonNull(source, "candidate");
        this.candidates = Collections.unmodifiableList(copy);
    }

    /** Returns the next candidate and records it as attempted, or null when exhausted. */
    public synchronized StreamSource next() {
        while (cursor < candidates.size()) {
            StreamSource candidate = candidates.get(cursor++);
            if (attemptedIds.add(candidate.id())) return candidate;
        }
        return null;
    }

    public synchronized int attemptedCount() {
        return attemptedIds.size();
    }

    public synchronized int remainingCount() {
        return candidates.size() - cursor;
    }

    /** Starts a new bounded playback cycle; callers must use this only for an explicit retry/new session. */
    public synchronized void reset() {
        cursor = 0;
        attemptedIds.clear();
    }

    public synchronized boolean exhausted() {
        return cursor >= candidates.size();
    }
}
