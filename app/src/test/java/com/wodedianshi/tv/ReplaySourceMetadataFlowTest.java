package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.util.Arrays;
import org.junit.Test;

/** Pure-Java guard for preserving M3U replay metadata on discovery candidates. */
public class ReplaySourceMetadataFlowTest {
    @Test public void manualImportOwnerIsStableAndDoesNotExposePlaylistCredentials() {
        String identity = "https://feed.example/list.m3u?token=private-secret";
        String first = MainActivity.importedPlaylistSourceId(identity, "#EXTM3U");
        String second = MainActivity.importedPlaylistSourceId(identity, "#EXTM3U");
        String other = MainActivity.importedPlaylistSourceId(
                "https://feed.example/other.m3u?token=private-secret", "#EXTM3U");

        assertEquals(first, second);
        assertFalse(first.contains("private-secret"));
        assertFalse(first.contains("feed.example"));
        assertTrue(first.startsWith("import-"));
        org.junit.Assert.assertNotEquals(first, other);
    }

    @Test public void manualM3uCatchupCorrectionSurvivesIntoRoomReplayMetadata() {
        String playlist = "#EXTM3U\n"
                + "#EXTINF:-1 tvg-id=\"cctv1\" tvg-name=\"CCTV-1\" "
                + "catchup=\"append\" catchup-source=\"https://replay.example/$utc.m3u8\" "
                + "catchup-days=\"7\" catchup-correction=\"+1.5\",CCTV-1\n"
                + "https://live.example/cctv1.m3u8\n";
        final PlaylistParser.ChannelSource[] parsed = new PlaylistParser.ChannelSource[1];
        assertEquals(1, PlaylistParser.parseEach(playlist, 4, entry -> parsed[0] = entry));
        assertNotNull(parsed[0]);

        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata metadata =
                MainActivity.replayMetadataFromPlaylistEntry(parsed[0], "import-owner-123");

        assertEquals("append", metadata.catchup);
        assertEquals("https://replay.example/$utc.m3u8", metadata.catchupSource);
        assertEquals("7", metadata.catchupDays);
        assertEquals("+1.5", metadata.catchupCorrection);
        assertEquals("import-owner-123", metadata.playlistSourceId);
        assertEquals("cctv1", metadata.tvgId);
        assertEquals("CCTV-1", metadata.tvgName);
    }

    @Test public void miguPlaylistHeaderCatchupIsInheritedByEveryImportedChannel() {
        String playlist = "#EXTM3U x-tvg-url=\"https://epg.example/playback.xml\" "
                + "catchup=\"append\" catchup-days=\"7\" "
                + "catchup-source=\"?playbackbegin=${(b)yyyyMMddHHmmss}&playbackend=${(e)yyyyMMddHHmmss}\"\n"
                + "#EXTINF:-1 tvg-id=\"cctv1\" tvg-name=\"CCTV-1\" group-title=\"央视\",CCTV-1\n"
                + "https://migu-proxy.example/live/123456\n"
                + "#EXTINF:-1 tvg-id=\"cctv2\" tvg-name=\"CCTV-2\" group-title=\"央视\",CCTV-2\n"
                + "https://migu-proxy.example/live/123457\n";
        final java.util.ArrayList<PlaylistParser.ChannelSource> parsed = new java.util.ArrayList<>();
        assertEquals(2, PlaylistParser.parseEach(playlist, 8, parsed::add));
        assertEquals(2, parsed.size());
        for (int i = 0; i < parsed.size(); i++) {
            PlaylistParser.ChannelSource entry = parsed.get(i);
            com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata metadata =
                    MainActivity.replayMetadataFromPlaylistEntry(entry, "migu-playlist-owner");
            assertEquals("append", metadata.catchup);
            assertEquals("7", metadata.catchupDays);
            assertEquals("?playbackbegin=${(b)yyyyMMddHHmmss}&playbackend=${(e)yyyyMMddHHmmss}",
                    metadata.catchupSource);
            assertEquals(i == 0 ? "cctv1" : "cctv2", metadata.tvgId);
            assertEquals("migu-playlist-owner", metadata.playlistSourceId);
        }
    }

    @Test public void manualMiguCdnImportGetsProviderReplayContractWithoutLosingTvgIdentity() {
        String playlist = "#EXTM3U\n"
                + "#EXTINF:-1 tvg-id=\"CCTV1\" tvg-name=\"CCTV-1\" group-title=\"央视\",CCTV-1\n"
                + "https://gslbmgsplive.miguvideo.com/live/cctv1.m3u8?ProgramID=923287211&token=short-lived\n";
        final PlaylistParser.ChannelSource[] parsed = new PlaylistParser.ChannelSource[1];
        assertEquals(1, PlaylistParser.parseEach(playlist, 2, entry -> parsed[0] = entry));
        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata metadata =
                MainActivity.replayMetadataFromPlaylistEntry(parsed[0], "manual-migu-owner");
        assertEquals("append", metadata.catchup);
        assertEquals(MiguReplayPolicy.CATCHUP_SOURCE, metadata.catchupSource);
        assertEquals("7", metadata.catchupDays);
        assertEquals("CCTV1", metadata.tvgId);
        assertEquals("manual-migu-owner", metadata.playlistSourceId);
    }


    @Test public void explicitChinaFeedScopeEnablesMiguCatchupForUnrecognizedChannelLabels() {
        String playlist = "#EXTM3U\\n"
                + "#EXTINF:-1,专项测试频道\\n"
                + "https://gslbmgsplive.miguvideo.com/live/test.m3u8?ProgramID=923287211&token=short-lived\\n";
        final PlaylistParser.ChannelSource[] parsed = new PlaylistParser.ChannelSource[1];
        assertEquals(1, PlaylistParser.parseEach(playlist, 2, entry -> parsed[0] = entry));

        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata china =
                MainActivity.replayMetadataFromPlaylistEntry(parsed[0], "china-feed-owner", "china");
        assertEquals("append", china.catchup);
        assertEquals(MiguReplayPolicy.CATCHUP_SOURCE, china.catchupSource);
        assertEquals("7", china.catchupDays);
        assertEquals("migu:923287211", china.tvgId);

        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata global =
                MainActivity.replayMetadataFromPlaylistEntry(parsed[0], "global-feed-owner", "global");
        assertEquals("", global.catchup);
        assertEquals("", global.catchupSource);
    }

    @Test public void discoveredMiguCdnEntryGetsReplayContractOnlyInChinaScope() {
        String feed = SourceDiscoveryFeedCatalog.feeds()[0];
        String sourceId = SourceDiscoveryFeedCatalog.sourceId(feed);
        SourceUpdateWorker.Entry china = new SourceUpdateWorker.Entry(
                "CCTV-1", "https://gslbmgsplive.miguvideo.com/live/cctv1.m3u8?ProgramID=923287211",
                "央视", false, "china", "CCTV1", "CCTV-1", "", "", "", sourceId);
        assertEquals("append", china.catchup);
        assertEquals(MiguReplayPolicy.CATCHUP_SOURCE, china.catchupSource);
        assertEquals("7", china.catchupDays);
        assertEquals("CCTV1", china.tvgId);
        SourceUpdateWorker.Entry global = new SourceUpdateWorker.Entry(
                "CCTV-1", "https://gslbmgsplive.miguvideo.com/live/cctv1.m3u8?ProgramID=923287211",
                "央视", false, "global", "CCTV1", "CCTV-1", "", "", "", sourceId);
        assertEquals("", global.catchup);
        assertEquals("", global.catchupSource);
    }

    @Test public void MiguProviderFallbackDoesNotReplaceCanonicalChannelTvgId() {
        SourceUpdateWorker.Entry entry = new SourceUpdateWorker.Entry(
                "CETV2", "http://hlsztemgsplive.miguvideo.com:8080/live/cetv2.m3u8?ProgramID=923287211",
                "央视频道", false, "china", "", "CETV2", "", "", "", "migu-feed-owner");
        assertEquals("", entry.tvgId);
        assertEquals("CETV2", entry.tvgName);
        assertEquals("migu:923287211", entry.replayTvgId);
        assertEquals("append", entry.catchup);
        assertEquals("CETV2", MiguReplayPolicy.withDefaults(
                entry.url, "china", "", "", "", "", "CETV2", "CETV2").replayTvgId);
    }

    @Test public void discoveryEntryRetainsReplayAttributesAndFeedIdentity() {
        String feed = SourceDiscoveryFeedCatalog.feeds()[0];
        String sourceId = SourceDiscoveryFeedCatalog.sourceId(feed);
        SourceUpdateWorker.Entry entry = new SourceUpdateWorker.Entry(
                "CCTV-1", "https://example.test/live.m3u8", "央视频道", false, "china",
                "cctv1", "CCTV-1", "append",
                "https://replay.example/{utc}.m3u8", "7", sourceId);

        assertEquals("append", entry.catchup);
        assertEquals("https://replay.example/{utc}.m3u8", entry.catchupSource);
        assertEquals("7", entry.catchupDays);
        assertEquals(sourceId, entry.playlistSourceId);
        assertTrue(entry.exactRecordFields().containsAll(Arrays.asList(
                "append", "https://replay.example/{utc}.m3u8", "7", sourceId)));
    }
}
