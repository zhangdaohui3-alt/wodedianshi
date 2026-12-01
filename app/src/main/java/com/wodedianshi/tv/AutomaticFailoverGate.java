package com.wodedianshi.tv;

/**
 * Atomically permits at most one automatic failover for a playback session.
 *
 * A new playback session has a new media id, so a later tune can fail over
 * independently while duplicate callbacks from the previous tune are ignored.
 */
final class AutomaticFailoverGate {
    private String claimedMediaId = "";

    synchronized boolean claim(String mediaId) {
        if (mediaId == null || mediaId.isEmpty() || mediaId.equals(claimedMediaId)) {
            return false;
        }
        claimedMediaId = mediaId;
        return true;
    }
}
