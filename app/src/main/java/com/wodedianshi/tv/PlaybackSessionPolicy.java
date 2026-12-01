package com.wodedianshi.tv;

/**
 * Pure admission gate for callbacks that may mutate the active live-playback UI.
 *
 * Player instances can be reused across channel changes. A callback is current
 * only while its owner is still the active player, the current media identity
 * is non-empty and matches the player's current item, and the Activity is in
 * an active live session. This deliberately does not infer rendered output.
 */
final class PlaybackSessionPolicy {
    private PlaybackSessionPolicy() { }

    static boolean isCurrent(Object callbackOwner, Object activeOwner,
            String activeMediaId, String playerMediaId,
            boolean liveSession, boolean activityStarted) {
        return callbackOwner != null
                && callbackOwner == activeOwner
                && activeMediaId != null
                && !activeMediaId.isEmpty()
                && activeMediaId.equals(playerMediaId)
                && liveSession
                && activityStarted;
    }
}
