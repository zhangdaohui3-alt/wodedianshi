package com.wodedianshi.tv.db;

/**
 * Merges replay metadata for a persisted route without guessing ownership.
 *
 * Room's backup_sources identity is (channelId, url). If the same URL is
 * discovered through different playlist feeds, that row cannot represent
 * both providers' catch-up contracts. Preserve replay only when every piece
 * of ownership metadata agrees; otherwise mark the route ambiguous.
 */
final class ReplaySourceOwnershipPolicy {
    private ReplaySourceOwnershipPolicy() { }

    static RoomCatalogueWriter.SourceReplayMetadata merge(
            RoomCatalogueWriter.SourceReplayMetadata previous,
            RoomCatalogueWriter.SourceReplayMetadata incoming) {
        if (incoming == null) {
            return previous == null
                    ? new RoomCatalogueWriter.SourceReplayMetadata("", "", "", "", "")
                    : previous;
        }
        if (previous == null) return incoming;
        if (same(previous, incoming)) return previous;
        return new RoomCatalogueWriter.SourceReplayMetadata("", "", "", "",
                com.wodedianshi.tv.PlaylistSourceIdentityPolicy.AMBIGUOUS_ID);
    }

    private static boolean same(RoomCatalogueWriter.SourceReplayMetadata left,
            RoomCatalogueWriter.SourceReplayMetadata right) {
        return left.playlistSourceId.equals(right.playlistSourceId)
                && left.catchup.equals(right.catchup)
                && left.catchupSource.equals(right.catchupSource)
                && left.catchupDays.equals(right.catchupDays)
                && left.catchupCorrection.equals(right.catchupCorrection);
    }
}
