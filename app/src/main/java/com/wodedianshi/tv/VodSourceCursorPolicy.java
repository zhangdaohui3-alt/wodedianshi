package com.wodedianshi.tv;

import java.util.List;

/** Stable-ID cursor helpers for bounded multi-source VOD catalogue pagination. */
public final class VodSourceCursorPolicy {
    private VodSourceCursorPolicy() {}

    /** Resolve the next provider by identity; a removed cursor safely restarts at the first. */
    public static int startIndex(List<String> orderedSourceIds, String cursorSourceId) {
        if (orderedSourceIds == null || orderedSourceIds.isEmpty()) return 0;
        if (cursorSourceId == null || cursorSourceId.isEmpty()) return 0;
        for (int i = 0; i < orderedSourceIds.size(); i++) {
            String id = orderedSourceIds.get(i);
            if (cursorSourceId.equals(id)) return i;
        }
        return 0;
    }

    /** Return the next provider ID, wrapping to the first provider after the final batch. */
    public static String nextCursor(List<String> orderedSourceIds, int endExclusive) {
        if (orderedSourceIds == null || orderedSourceIds.isEmpty()) return "";
        if (endExclusive < 0 || endExclusive > orderedSourceIds.size()) return "";
        return endExclusive < orderedSourceIds.size()
                ? safe(orderedSourceIds.get(endExclusive))
                : safe(orderedSourceIds.get(0));
    }

    /** Advance after each bounded attempt; a failed provider must not block later providers. */
    public static boolean shouldAdvanceAfterBatch(boolean hasRequestFailure,
                                                  boolean hasUnfinishedRequest) {
        // Failed providers are recorded in their own health state and retried on
        // a later catalogue refresh. Pending tasks are cancelled at the batch
        // deadline, so neither condition should pin the shared source cursor.
        return true;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
