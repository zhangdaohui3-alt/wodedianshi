package com.wodedianshi.tv;

/**
 * Atomically permits at most one automatic failover for a playback generation.
 *
 * Media ids are formed as "<generation>:<channel>:<source>". Generations are
 * monotonically increasing within MainActivity. Remembering the highest
 * admitted generation prevents a delayed callback from an older session from
 * becoming eligible again after a newer session has already failed over.
 */
final class AutomaticFailoverGate {
    private long highestClaimedGeneration = -1L;

    synchronized boolean claim(String mediaId) {
        if (mediaId == null || mediaId.isEmpty()) {
            return false;
        }
        int separator = mediaId.indexOf(':');
        if (separator <= 0) {
            return false;
        }
        final long generation;
        try {
            generation = Long.parseLong(mediaId.substring(0, separator));
        } catch (NumberFormatException malformedIdentity) {
            return false;
        }
        if (generation < 0L || generation <= highestClaimedGeneration) {
            return false;
        }
        highestClaimedGeneration = generation;
        return true;
    }
}
