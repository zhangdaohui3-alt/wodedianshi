package com.wodedianshi.tv;

import android.content.Context;
import androidx.room.RoomDatabase;
import com.wodedianshi.tv.db.ReplayRouteEntity;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import java.util.Collections;
import java.util.List;

/**
 * Transactional adapter for independently sourced replay routes.
 * Call importFeed from a worker thread; UI and playback ownership stay in MainActivity.
 */
public final class ReplayRouteFeedStore {
    private ReplayRouteFeedStore() {}

    public static final class ImportResult {
        public final int imported;
        public final int rejected;
        ImportResult(int imported, int rejected) {
            this.imported = imported;
            this.rejected = rejected;
        }
    }

    public static ImportResult importFeed(Context context, String feedId,
            String json, long fetchedAt) {
        if (context == null) return new ImportResult(0, 0);
        ReplayRouteFeedParser.Result parsed = ReplayRouteFeedParser.parse(feedId, json, fetchedAt);
        if (parsed.routes.isEmpty()) return new ImportResult(0, parsed.rejectedRows);
        com.wodedianshi.tv.db.AppDatabase database =
                RoomDatabaseProvider.get(context.getApplicationContext());
        database.runInTransaction(() -> {
            // Replace one feed atomically; a malformed/empty response never erases
            // the last known-good replay route snapshot.
            database.replayRouteDao().clearFeed(feedId.trim());
            database.replayRouteDao().upsert(parsed.routes);
        });
        return new ImportResult(parsed.routes.size(), parsed.rejectedRows);
    }

    public static List<ReplayRouteEntity> routesForChannel(Context context, String channelKey) {
        if (context == null || channelKey == null || channelKey.trim().isEmpty())
            return Collections.emptyList();
        return RoomDatabaseProvider.get(context.getApplicationContext())
                .replayRouteDao().forChannel(channelKey.trim());
    }
}
