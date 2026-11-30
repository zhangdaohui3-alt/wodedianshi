package com.wodedianshi.tv;

/**
 * Keeps first-run discovery UI behind the durable Room restore. A completed
 * catalogue must not briefly look like a new crawl on every Activity launch.
 */
final class InitialDiscoveryProgressVisibilityPolicy {
    private InitialDiscoveryProgressVisibilityPolicy() {}

    static boolean shouldShow(boolean startupDataReady, long completedAt,
            boolean finalCataloguePending) {
        return startupDataReady && (completedAt <= 0L || finalCataloguePending);
    }
}
