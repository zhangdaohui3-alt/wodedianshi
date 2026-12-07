package com.wodedianshi.tv.db;

import androidx.room.Room;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.List;
import static org.junit.Assert.*;

/** Uses a named on-disk Room database and reopens it to verify replay metadata durability. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE)
public class RoomReplayMetadataPersistenceTest {
    private static final String DATABASE = "replay-metadata-persistence-test.db";

    private static AppDatabase open(Context context) {
        return Room.databaseBuilder(context, AppDatabase.class, DATABASE)
                .allowMainThreadQueries()
                .build();
    }

    @Test public void persistedCapabilityResolvesOnlyExactRouteAfterReopen() {
        Context context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DATABASE);

        AppDatabase first = open(context);
        try {
            ChannelDao dao = first.channelDao();
            dao.writeChannelWithSources(new CategoryEntity("live", "Live", 0),
                    new ChannelEntity("channel-2", "CCTV2|live", "CCTV-2",
                            "https://live.example/cctv2.m3u8", "CCTV", "live",
                            "cctv2", "CCTV-2", "[]", 0, 0),
                    java.util.Arrays.asList(
                            new BackupSourceEntity("channel-2",
                                    "https://live.example/cctv2.m3u8", 0, "[]",
                                    "append", "utc={utc}&duration={duration}",
                                    "7", "custom.feed-a"),
                            new BackupSourceEntity("channel-2",
                                    "https://backup.example/cctv2.m3u8", 1, "[]",
                                    "append", "utc={utc}", "2",
                                    com.wodedianshi.tv.PlaylistSourceIdentityPolicy.AMBIGUOUS_ID)));
            first.replayProviderCapabilityDao().upsert(
                    new ReplayProviderCapabilityEntity("epg-a", "channel-2",
                            "custom.feed-a", com.wodedianshi.tv.M3uCatchupProviderResolver.RESOLVER_ID,
                            7L * 24L * 60L * 60L * 1000L, true, 0, 1L));
            first.replayProviderCapabilityDao().upsert(
                    new ReplayProviderCapabilityEntity("epg-ambiguous", "channel-2",
                            com.wodedianshi.tv.PlaylistSourceIdentityPolicy.AMBIGUOUS_ID,
                            com.wodedianshi.tv.M3uCatchupProviderResolver.RESOLVER_ID,
                            7L * 24L * 60L * 60L * 1000L, true, 1, 1L));
        } finally {
            first.close();
        }

        AppDatabase reopened = open(context);
        try {
            RoomM3uCatchupSourceLookup lookup = new RoomM3uCatchupSourceLookup(
                    reopened.replayProviderCapabilityDao(), reopened.channelDao());
            com.wodedianshi.tv.M3uCatchupProviderResolver.ChannelSource resolved =
                    lookup.find("epg-a", "channel-2");
            assertNotNull(resolved);
            assertEquals("https://live.example/cctv2.m3u8", resolved.liveUrl);
            assertEquals("utc={utc}&duration={duration}", resolved.catchupSource);
            assertNull("Ambiguous persisted playlist identity must fail closed",
                    lookup.find("epg-ambiguous", "channel-2"));
        } finally {
            reopened.close();
            context.deleteDatabase(DATABASE);
        }
    }

    @Test public void liveSelectionRetentionPreservesCatchupCorrectionAndRetention() {
        ChannelEntity channel = new ChannelEntity("channel-retained", "CCTV1|live",
                "CCTV-1", "https://live.example/cctv1.m3u8", "CCTV",
                "live", "cctv1", "CCTV-1", "[]", 0, 0);
        RoomCatalogueWriter.PreparedChannel prepared =
                new RoomCatalogueWriter.PreparedChannel(channel, new java.util.ArrayList<>());
        BackupSourceEntity selected = new BackupSourceEntity("channel-retained",
                "https://live.example/cctv1.m3u8", 0, "[]", "append",
                "utc={utc}", "7", "-4.0", "custom.playlist-a");
        java.util.Map<String, BackupSourceEntity> oldSources = new java.util.HashMap<>();
        oldSources.put(selected.url, selected);

        RoomCatalogueWriter.retainLiveSelection(prepared, oldSources, selected.url, url -> true);

        assertEquals(1, prepared.sources.size());
        BackupSourceEntity restored = prepared.sources.get(0);
        assertEquals("7", restored.catchupDays);
        assertEquals("-4.0", restored.catchupCorrection);
        assertEquals("custom.playlist-a", restored.playlistSourceId);
    }

    @Test public void replayMetadataSurvivesDatabaseCloseAndReopen() {
        Context context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DATABASE);

        AppDatabase first = open(context);
        try {
            ChannelDao dao = first.channelDao();
            CategoryEntity category = new CategoryEntity("live", "Live", 0);
            ChannelEntity channel = new ChannelEntity("channel-1", "CCTV1|live",
                    "CCTV-1", "https://live.example/cctv1.m3u8", "CCTV",
                    "live", "cctv1", "CCTV-1", "[]", 0, 0);
            dao.writeChannelWithSources(category, channel, java.util.Arrays.asList(
                    new BackupSourceEntity("channel-1", "https://live.example/cctv1.m3u8",
                            0, "[]", "append",
                            "https://replay.example/cctv1?utc={utc}&duration={duration}",
                            "7", "custom.playlist-a"),
                    new BackupSourceEntity("channel-1", "https://backup.example/cctv1.m3u8",
                            1, "[]", "", "", "", "")));
        } finally {
            first.close();
        }

        AppDatabase reopened = open(context);
        try {
            List<ChannelWithSources> rows =
                    reopened.channelDao().getChannelsByCategory("live");
            assertEquals(1, rows.size());
            List<BackupSourceEntity> sources = rows.get(0).getSourcesInPriorityOrder();
            assertEquals(2, sources.size());

            RoomCatalogueReader.ChannelRecord restored =
                    new RoomCatalogueReader.ChannelRecord(rows.get(0).channel, sources);
            assertEquals(1, restored.backupSourceReplay.size());
            RoomCatalogueWriter.SourceReplayMetadata metadata =
                    restored.backupSourceReplay.get("https://live.example/cctv1.m3u8");
            assertNotNull(metadata);
            assertEquals("append", metadata.catchup);
            assertEquals("https://replay.example/cctv1?utc={utc}&duration={duration}",
                    metadata.catchupSource);
            assertEquals("7", metadata.catchupDays);
            assertEquals("custom.playlist-a", metadata.playlistSourceId);
            assertFalse(restored.backupSourceReplay.containsKey(
                    "https://backup.example/cctv1.m3u8"));
        } finally {
            reopened.close();
            context.deleteDatabase(DATABASE);
        }
    }
}
