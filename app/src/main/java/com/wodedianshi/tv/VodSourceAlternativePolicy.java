package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Ordered, forward-only traversal of cross-provider alternatives. */
public final class VodSourceAlternativePolicy {
    private VodSourceAlternativePolicy() {}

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
