package com.wodedianshi.tv;

/** Validation rules for persisted playlist provenance. */
public final class PlaylistSourceIdentityPolicy {
    public static final String AMBIGUOUS_ID = "__ambiguous__";
    private PlaylistSourceIdentityPolicy() {}

    /** Empty legacy identity and conflicting-feed marker are never replayable. */
    public static boolean isUsable(String sourceId) {
        if (sourceId == null) return false;
        String value = sourceId.trim();
        return !value.isEmpty() && !AMBIGUOUS_ID.equals(value);
    }
}
