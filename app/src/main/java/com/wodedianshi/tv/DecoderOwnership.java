package com.wodedianshi.tv;

/** One process-wide owner; tokens do not retain an Activity. */
final class DecoderOwnership {
    private Object owner;
    private boolean quarantined;
    synchronized boolean acquire(Object token) {
        if (token == null || quarantined || (owner != null && owner != token)) return false;
        owner = token;
        return true;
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
}
