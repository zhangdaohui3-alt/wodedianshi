package com.wodedianshi.tv;

import com.wodedianshi.tv.db.RoomCatalogueWriter;

/**
 * Fail-closed ownership merge for replay metadata stored on a (channel,url) route.
 * One URL may be discovered from multiple M3U feeds; conflicting provider rules
 * must never be resolved by whichever feed happened to be processed last.
 */
public final class ReplaySourceOwnershipPolicy {
    public static final String AMBIGUOUS_SOURCE_ID = "ambiguous";
    private ReplaySourceOwnershipPolicy() {}

    public static RoomCatalogueWriter.SourceReplayMetadata merge(
            RoomCatalogueWriter.SourceReplayMetadata previous,
            RoomCatalogueWriter.SourceReplayMetadata incoming) {
        if (incoming == null) return emptyIfNull(previous);
        if (isEmpty(incoming)) return emptyIfNull(previous);
        if (previous == null || isEmpty(previous)) return incoming;
        if (AMBIGUOUS_SOURCE_ID.equals(previous.playlistSourceId)) return ambiguous();
        if (same(previous, incoming)) return preferKnownOwner(previous, incoming);
        return ambiguous();
    }

    private static RoomCatalogueWriter.SourceReplayMetadata emptyIfNull(
            RoomCatalogueWriter.SourceReplayMetadata value) {
        return value == null ? new RoomCatalogueWriter.SourceReplayMetadata("", "", "", "") : value;
    }

    private static boolean isEmpty(RoomCatalogueWriter.SourceReplayMetadata value) {
        return value.catchup.isEmpty() && value.catchupSource.isEmpty()
                && value.catchupDays.isEmpty() && value.catchupCorrection.isEmpty()
                && value.playlistSourceId.isEmpty()
                && value.tvgId.isEmpty() && value.tvgName.isEmpty();
    }

    private static RoomCatalogueWriter.SourceReplayMetadata preferKnownOwner(
            RoomCatalogueWriter.SourceReplayMetadata a,
            RoomCatalogueWriter.SourceReplayMetadata b) {
        if (a.playlistSourceId.isEmpty() && !b.playlistSourceId.isEmpty()) return b;
        if (!a.playlistSourceId.isEmpty() && b.playlistSourceId.isEmpty()) return a;
        return a;
    }

    private static boolean same(RoomCatalogueWriter.SourceReplayMetadata a,
            RoomCatalogueWriter.SourceReplayMetadata b) {
        return a.catchup.equals(b.catchup) && a.catchupSource.equals(b.catchupSource)
                && a.catchupDays.equals(b.catchupDays)
                && a.catchupCorrection.equals(b.catchupCorrection)
                && a.playlistSourceId.equals(b.playlistSourceId)
                && a.tvgId.equals(b.tvgId) && a.tvgName.equals(b.tvgName);
    }

    private static RoomCatalogueWriter.SourceReplayMetadata ambiguous() {
        return new RoomCatalogueWriter.SourceReplayMetadata("", "", "", AMBIGUOUS_SOURCE_ID);
    }
}
