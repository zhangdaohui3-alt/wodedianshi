package com.wodedianshi.tv;

/**
 * Process-wide serialization point for writes to the shared channel catalogue.
 * Both WorkManager workers run in the app process and must use this same lock.
 */
final class ChannelCatalogCommitLock {
    static final Object LOCK = new Object();
    private ChannelCatalogCommitLock() {}
}
