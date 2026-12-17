package com.wodedianshi.tv;

import java.util.List;

/** Stable-ID cursor helpers for bounded multi-source VOD catalogue pagination. */
public final class VodSourceCursorPolicy {
    private VodSourceCursorPolicy() {}

    /** Explicit end-of-pool marker; unlike a wrapped cursor it prevents duplicate batches. */
    public static final String END_CURSOR = "\\u0000<END>";

    /** Resolve the next provider by identity; a removed cursor safely restarts at the first. */
    public static int startIndex(List<String> orderedSourceIds, String cursorSourceId) {
        if (orderedSourceIds == null || orderedSourceIds.isEmpty()) return 0;
        if (END_CURSOR.equals(cursorSourceId)) return orderedSourceIds.size();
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

    /** Advance without wrapping so independent provider pools can finish at different times. */
    public static String nextCursorOrEnd(List<String> orderedSourceIds, int endExclusive) {
        if (orderedSourceIds == null || orderedSourceIds.isEmpty()) return END_CURSOR;
        if (endExclusive < 0 || endExclusive > orderedSourceIds.size()) return END_CURSOR;
        return endExclusive < orderedSourceIds.size()
                ? safe(orderedSourceIds.get(endExclusive)) : END_CURSOR;
    }

    /** Advance the source cursor after an attempted batch, even when a provider fails. */
    public static boolean shouldAdvanceAfterBatch(boolean hasRequestFailure,
                                                  boolean hasUnfinishedRequest) {
        // Failure and timeout must not pin later providers. The caller separately
        // tracks whether the whole page cycle is complete before increasing page.
        return true;
    }

    /** A batch is complete only when every submitted request finished successfully. */
    public static boolean isBatchComplete(boolean hasRequestFailure,
                                          boolean hasUnfinishedRequest) {
        return !hasRequestFailure && !hasUnfinishedRequest;
    }

    /** Continue scanning when the initial batch is incomplete or later providers exist. */
    public static boolean shouldContinueAfterInitialBatch(boolean batchComplete,
                                                          boolean hasLaterSources) {
        return !batchComplete || hasLaterSources;
    }

    /** Advance the catalogue page only after every source batch in that page cycle is complete. */
    public static int completedPageAfterSourceCycle(int currentPage, boolean cycleComplete,
                                                     boolean lastSourceBatch) {
        int page = Math.max(0, currentPage);
        return cycleComplete && lastSourceBatch ? page + 1 : page;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
