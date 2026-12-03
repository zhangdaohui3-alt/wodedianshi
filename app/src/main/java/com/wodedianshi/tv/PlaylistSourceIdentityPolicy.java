package com.wodedianshi.tv;

/** Fail-closed merge rules for provenance attached to a discovered playlist route. */
public final class PlaylistSourceIdentityPolicy {
    public static final String AMBIGUOUS_ID = "!ambiguous-playlist-source!";
    private PlaylistSourceIdentityPolicy() {}

    /**
     * A route observed in two different feed identities is not safely
     * attributable to either one. Keep the ambiguity marker sticky until the
     * route itself is retired and rediscovered as a new catalogue row.
     */
    public static String merge(String currentId, String incomingId) {
        String current = clean(currentId), incoming = clean(incomingId);
        if (AMBIGUOUS_ID.equals(current) || AMBIGUOUS_ID.equals(incoming))
            return AMBIGUOUS_ID;
        if (current.isEmpty()) return incoming;
        if (incoming.isEmpty() || current.equals(incoming)) return current;
        return AMBIGUOUS_ID;
    }

    public static boolean isUsable(String sourceId) {
        String value = clean(sourceId);
        return !value.isEmpty() && !AMBIGUOUS_ID.equals(value);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
