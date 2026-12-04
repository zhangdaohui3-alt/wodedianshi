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
