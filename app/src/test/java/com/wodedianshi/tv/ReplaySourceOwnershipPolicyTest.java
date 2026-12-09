package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import org.junit.Test;
import com.wodedianshi.tv.db.RoomCatalogueWriter;

public class ReplaySourceOwnershipPolicyTest {
    private static RoomCatalogueWriter.SourceReplayMetadata metadata(
            String mode,String template,String days,String feed) {
        return new RoomCatalogueWriter.SourceReplayMetadata(mode,template,days,feed);
    }

    @Test public void sameFeedMetadataRemainsUsable() {
        RoomCatalogueWriter.SourceReplayMetadata first=metadata("append",
                "https://replay.example/{utc}.m3u8","7","m3u-feed-a");
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(
                first,metadata("append","https://replay.example/{utc}.m3u8","7","m3u-feed-a"));
        assertEquals("append",merged.catchup);
        assertEquals("m3u-feed-a",merged.playlistSourceId);
    }

    @Test public void conflictingFeedOwnershipFailsClosedInsteadOfLastWriterWins() {
        RoomCatalogueWriter.SourceReplayMetadata first=metadata("append",
                "https://replay-a.example/{utc}.m3u8","7","m3u-feed-a");
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(
                first,metadata("shift","","3","m3u-feed-b"));
        assertEquals("",merged.catchup);
        assertEquals("",merged.catchupSource);
        assertEquals("",merged.catchupDays);
        assertEquals(ReplaySourceOwnershipPolicy.AMBIGUOUS_SOURCE_ID,merged.playlistSourceId);
        RoomCatalogueWriter.SourceReplayMetadata later=ReplaySourceOwnershipPolicy.merge(
                merged,metadata("append","https://replay-c.example/{utc}.m3u8","9","m3u-feed-c"));
        assertEquals("",later.catchup);
        assertEquals(ReplaySourceOwnershipPolicy.AMBIGUOUS_SOURCE_ID,later.playlistSourceId);
    }

    @Test public void sourceEpgIdentityIsRetainedWithItsExactRoute() {
        RoomCatalogueWriter.SourceReplayMetadata withEpg=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","https://replay.example/{utc}.m3u8","7","feed-a","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata same=ReplaySourceOwnershipPolicy.merge(withEpg,
                new RoomCatalogueWriter.SourceReplayMetadata("append","https://replay.example/{utc}.m3u8",
                        "7","feed-a","cctv1.cn","CCTV-1"));
        assertEquals("cctv1.cn",same.tvgId);
        assertEquals("CCTV-1",same.tvgName);
        RoomCatalogueWriter.SourceReplayMetadata conflict=ReplaySourceOwnershipPolicy.merge(withEpg,
                new RoomCatalogueWriter.SourceReplayMetadata("append","https://replay.example/{utc}.m3u8",
                        "7","feed-a","cctv2.cn","CCTV-2"));
        assertEquals("",conflict.tvgId);
        assertEquals(ReplaySourceOwnershipPolicy.AMBIGUOUS_SOURCE_ID,conflict.playlistSourceId);
    }

    @Test public void conflictingTimeCorrectionCannotBeResolvedByLastWriterWins() {
        RoomCatalogueWriter.SourceReplayMetadata first=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","?start={utc}","7","-4.0","feed-a","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata same=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","?start={utc}","7","-4.0","feed-a","cctv1.cn","CCTV-1");
        assertEquals("-4.0",ReplaySourceOwnershipPolicy.merge(first,same).catchupCorrection);
        RoomCatalogueWriter.SourceReplayMetadata conflict=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","?start={utc}","7","+2.0","feed-a","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(first,conflict);
        assertEquals("",merged.catchupCorrection);
        assertEquals(ReplaySourceOwnershipPolicy.AMBIGUOUS_SOURCE_ID,merged.playlistSourceId);
    }

    @Test public void genericImportMetadataCanBeEnrichedWithVerifiedFeedOwner() {
        RoomCatalogueWriter.SourceReplayMetadata generic=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","https://replay.example/{utc}.m3u8","7","","","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata verified=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","https://replay.example/{utc}.m3u8","7","feed-a","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(generic,verified);
        assertEquals("append",merged.catchup);
        assertEquals("feed-a",merged.playlistSourceId);
        assertEquals("cctv1.cn",merged.tvgId);
    }

    @Test public void differentVerifiedOwnersRemainAmbiguousEvenWhenReplayRulesMatch() {
        RoomCatalogueWriter.SourceReplayMetadata first=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","https://replay.example/{utc}.m3u8","7","feed-a","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata second=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","https://replay.example/{utc}.m3u8","7","feed-b","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(first,second);
        assertEquals("",merged.catchup);
        assertEquals(ReplaySourceOwnershipPolicy.AMBIGUOUS_SOURCE_ID,merged.playlistSourceId);
    }

    @Test public void genericImportDoesNotOverrideVerifiedFeedOwner() {
        RoomCatalogueWriter.SourceReplayMetadata verified=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","https://replay.example/{utc}.m3u8","7","feed-a","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata generic=new RoomCatalogueWriter.SourceReplayMetadata(
                "append","https://replay.example/{utc}.m3u8","7","","","cctv1.cn","CCTV-1");
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(verified,generic);
        assertEquals("feed-a",merged.playlistSourceId);
    }

    @Test public void missingReplayMetadataDoesNotEraseKnownRouteMetadata() {
        RoomCatalogueWriter.SourceReplayMetadata known=metadata("append",
                "https://replay.example/{utc}.m3u8","7","m3u-feed-a");
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(
                known,metadata("","","",""));
        assertEquals("append",merged.catchup);
        assertEquals("https://replay.example/{utc}.m3u8",merged.catchupSource);
        assertEquals("7",merged.catchupDays);
        assertEquals("m3u-feed-a",merged.playlistSourceId);
    }

    @Test public void firstKnownMetadataCanPopulateAnEmptyLegacyRoute() {
        RoomCatalogueWriter.SourceReplayMetadata merged=ReplaySourceOwnershipPolicy.merge(
                metadata("","","",""),metadata("append","https://replay.example/{utc}.m3u8",
                        "7","m3u-feed-a"));
        assertEquals("append",merged.catchup);
        assertEquals("m3u-feed-a",merged.playlistSourceId);
    }
}
