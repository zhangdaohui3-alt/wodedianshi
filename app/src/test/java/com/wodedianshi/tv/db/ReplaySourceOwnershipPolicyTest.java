package com.wodedianshi.tv.db;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplaySourceOwnershipPolicyTest {
    private RoomCatalogueWriter.SourceReplayMetadata metadata(
            String sourceId, String mode, String template, String days) {
        return new RoomCatalogueWriter.SourceReplayMetadata(mode, template, days, sourceId);
    }

    @Test public void identicalDuplicateRouteMetadataRemainsReplayable() {
        RoomCatalogueWriter.SourceReplayMetadata first =
                metadata("feed.alpha", "append", "utc={utc}", "7");
        RoomCatalogueWriter.SourceReplayMetadata merged =
                ReplaySourceOwnershipPolicy.merge(first,
                        metadata("feed.alpha", "append", "utc={utc}", "7"));

        assertSame(first, merged);
        assertTrue(com.wodedianshi.tv.PlaylistSourceIdentityPolicy.isUsable(
                merged.playlistSourceId));
        assertEquals("utc={utc}", merged.catchupSource);
    }

    @Test public void sameUrlOwnedByDifferentFeedsBecomesAmbiguous() {
        RoomCatalogueWriter.SourceReplayMetadata merged =
                ReplaySourceOwnershipPolicy.merge(
                        metadata("feed.alpha", "append", "utc={utc}", "7"),
                        metadata("feed.beta", "append", "utcend={utcend}", "14"));

        assertEquals(com.wodedianshi.tv.PlaylistSourceIdentityPolicy.AMBIGUOUS_ID,
                merged.playlistSourceId);
        assertEquals("", merged.catchup);
        assertEquals("", merged.catchupSource);
        assertFalse(com.wodedianshi.tv.PlaylistSourceIdentityPolicy.isUsable(
                merged.playlistSourceId));
    }

    @Test public void differentCatchupCorrectionsOnSameRouteBecomeAmbiguous() {
        RoomCatalogueWriter.SourceReplayMetadata first =
                new RoomCatalogueWriter.SourceReplayMetadata("append", "utc={utc}", "7", "-4.0", "feed.alpha");
        RoomCatalogueWriter.SourceReplayMetadata second =
                new RoomCatalogueWriter.SourceReplayMetadata("append", "utc={utc}", "7", "+2.0", "feed.alpha");
        RoomCatalogueWriter.SourceReplayMetadata merged =
                ReplaySourceOwnershipPolicy.merge(first, second);
        assertEquals("__ambiguous__", merged.playlistSourceId);
        assertEquals("", merged.catchupCorrection);
    }

    @Test public void legacyUnknownOwnershipCannotBePromotedByASecondConflictingRecord() {
        RoomCatalogueWriter.SourceReplayMetadata merged =
                ReplaySourceOwnershipPolicy.merge(
                        metadata("", "append", "utc={utc}", "7"),
                        metadata("feed.alpha", "append", "utc={utc}", "7"));

        assertEquals("__ambiguous__", merged.playlistSourceId);
        assertFalse(com.wodedianshi.tv.PlaylistSourceIdentityPolicy.isUsable(
                merged.playlistSourceId));
    }

    @Test public void differencesInTemplateModeOrRetentionAreAmbiguous() {
        assertEquals(com.wodedianshi.tv.PlaylistSourceIdentityPolicy.AMBIGUOUS_ID,
                ReplaySourceOwnershipPolicy.merge(
                metadata("feed.alpha", "append", "utc={utc}", "7"),
                metadata("feed.alpha", "default", "https://replay.example/{utc}", "7"))
                .playlistSourceId);
        assertEquals("__ambiguous__", ReplaySourceOwnershipPolicy.merge(
                metadata("feed.alpha", "append", "utc={utc}", "7"),
                metadata("feed.alpha", "append", "utc={utc}", "14"))
                .playlistSourceId);
    }
}
