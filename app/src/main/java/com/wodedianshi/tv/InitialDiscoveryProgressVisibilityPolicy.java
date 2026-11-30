package com.wodedianshi.tv;

/**
 * Shows first-build progress only until a complete catalogue snapshot has
 * been durably published. After publication, startup restores the current
 * Room snapshot directly; a deferred final UI reload is not another crawl
 * and must never make a completed build look like it is running again.
 */
final class InitialDiscoveryProgressVisibilityPolicy {
    private InitialDiscoveryProgressVisibilityPolicy() {}

    static boolean shouldShow(boolean startupDataReady, long completedAt,
            boolean finalCataloguePending) {
        // The completion marker is committed with the published Room snapshot.
        // A pending in-memory refresh is a catalogue-load concern, not discovery.
        return startupDataReady && completedAt <= 0L;
    }
}
