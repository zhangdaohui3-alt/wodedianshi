package com.wodedianshi.tv;

/** One process-wide owner; tokens do not retain an Activity. */
final class DecoderOwnership {
    private Object owner;
    private boolean quarantined;
    private long leaseGeneration;

    synchronized boolean acquire(Object token) {
        if (token == null || quarantined || (owner != null && owner != token)) return false;
        owner = token;
        // Every successful acquisition represents a new resource handoff,
        // even when the same Activity token owns consecutive player instances.
        leaseGeneration++;
        return true;
    }

    synchronized long generation() {
        return leaseGeneration;
    }

    synchronized boolean isCurrent(Object token, long generation) {
        return token != null && owner == token && leaseGeneration == generation;
    }

    synchronized boolean isQuarantined() {
        return quarantined;
    }

    synchronized boolean availableTo(Object token) {
        return !quarantined && (owner == null || owner == token);
    }

    synchronized void release(Object token) {
        if (!quarantined && owner == token) owner = null;
    }

    synchronized boolean quarantine(Object token) {
        // A late callback from a former Activity may arrive after another
        // Activity has acquired the process-wide decoder lease. It may
        // quarantine an unowned process or its own lease, never a new owner.
        if (owner != null && owner != token) return false;
        quarantined = true;
        return true;
    }

    synchronized boolean quarantine(Object token, long generation) {
        // Also reject callbacks from an older player instance in the same
        // Activity; Activity identity alone is not a sufficient lease fence.
        if (!isCurrent(token, generation)) return false;
        quarantined = true;
        return true;
    }
}
