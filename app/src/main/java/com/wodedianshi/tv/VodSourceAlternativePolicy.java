package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Ordered, forward-only traversal of cross-provider alternatives. */
public final class VodSourceAlternativePolicy {
    private VodSourceAlternativePolicy() {}

    /**
     * Whether a provider identifier is understood by the cross-source retry executor.
     * Keep this whitelist aligned with retryNextSpiderSourceAlternative().
     */
    public static boolean isSupportedProviderIdentifier(String identifier) {
        if (identifier == null) return false;
        String value = identifier.trim();
        if (value.startsWith("cms:")) return value.length() > 4;
        if (value.startsWith("t4:")) return value.length() > 3;
        String[] parts = value.split(":", -1);
        return (parts.length == 3 || parts.length == 5) && "spider".equals(parts[0])
                && !parts[1].trim().isEmpty() && !parts[2].trim().isEmpty();
    }

    /**
     * Snapshot and executor share this exact eligibility test. It only promises
     * that a lookup can be attempted; the provider must still expose this episode.
     */
    public static boolean hasAttemptable(List<String> providerIdentifiers,
                                         String episodeName) {
        if (VodEpisodeRoutePolicy.normalizeEpisodeName(episodeName).isEmpty()
                || providerIdentifiers == null || providerIdentifiers.isEmpty()) {
            return false;
        }
        for (String identifier : providerIdentifiers) {
            if (isSupportedProviderIdentifier(identifier)) return true;
        }
        return false;
    }

    /**
     * Returns only candidates after the selected provider. Previously attempted
     * providers are intentionally excluded so failover cannot cycle backwards.
     */
    public static <T> List<T> after(List<T> candidates, int selectedIndex) {
        if (candidates == null || selectedIndex < 0 || selectedIndex >= candidates.size()
                || selectedIndex + 1 >= candidates.size()) {
            return Collections.emptyList();
        }
        ArrayList<T> remaining = new ArrayList<>(candidates.size() - selectedIndex - 1);
        for (int i = selectedIndex + 1; i < candidates.size(); i++) {
            T candidate = candidates.get(i);
            if (candidate != null) remaining.add(candidate);
        }
        return Collections.unmodifiableList(remaining);
    }
}
