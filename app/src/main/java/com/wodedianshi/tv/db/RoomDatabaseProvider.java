package com.wodedianshi.tv.db;

import android.content.Context;
import androidx.room.Room;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Provides the one authoritative catalogue database.
 *
 * The clean-start catalogue uses a new database filename intentionally: older
 * app builds kept an incomplete shadow Room catalogue. We do not import or
 * migrate that data; the current bundled catalogue seeds this fresh database.
 */
public final class RoomDatabaseProvider {
    private static volatile AppDatabase instance;

    private static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS catalogue_build_rows ("
                    + "rowId TEXT NOT NULL, sortOrder INTEGER NOT NULL, "
                    + "recordJson TEXT NOT NULL, PRIMARY KEY(rowId))");
            database.execSQL("CREATE INDEX IF NOT EXISTS "
                    + "index_catalogue_build_rows_sortOrder "
                    + "ON catalogue_build_rows(sortOrder)");
        }
    };

    private static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS manual_probe_queue ("
                + "owner TEXT NOT NULL, endpoint TEXT NOT NULL, url TEXT NOT NULL, "
                + "name TEXT NOT NULL, groupName TEXT NOT NULL, tvgId TEXT NOT NULL, tvgName TEXT NOT NULL, "
                + "ordinal INTEGER NOT NULL, processed INTEGER NOT NULL, PRIMARY KEY(owner,endpoint))");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_manual_probe_queue_owner_processed_ordinal_endpoint "
                + "ON manual_probe_queue(owner,processed,ordinal,endpoint)");
        }
    };

    private static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS manual_probe_quality ("
                + "owner TEXT NOT NULL, sourceKey TEXT NOT NULL, score INTEGER, failureStreak INTEGER, "
                + "PRIMARY KEY(owner,sourceKey))");
        }
    };

    private static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE catalogue_build_rows ADD COLUMN mergeIdentity TEXT NOT NULL DEFAULT ''");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_catalogue_build_rows_mergeIdentity_sortOrder "
                + "ON catalogue_build_rows(mergeIdentity,sortOrder)");
        }
    };

    private static final Migration MIGRATION_10_11 = new Migration(10, 11) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE manual_probe_quality ADD COLUMN observedAt INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static final Migration MIGRATION_11_12 = new Migration(11, 12) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Unknown legacy rows remain empty; never infer replay support from EPG.
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchup TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchupSource TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchupDays TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN playlistSourceId TEXT NOT NULL DEFAULT ''");
        }
    };

    private static final Migration MIGRATION_12_13 = new Migration(12, 13) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Old rows remain explicitly unmapped; never infer provider identity from channel labels.
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN tvgId TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN tvgName TEXT NOT NULL DEFAULT ''");
        }
    };

    private static final Migration MIGRATION_13_14 = new Migration(13, 14) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS epg_programmes ("
                    + "feedId TEXT NOT NULL, channelId TEXT NOT NULL, providerChannelId TEXT NOT NULL, "
                    + "startMillis INTEGER NOT NULL, endMillis INTEGER NOT NULL, title TEXT NOT NULL, "
                    + "description TEXT NOT NULL, fetchedAt INTEGER NOT NULL, "
                    + "PRIMARY KEY(feedId, channelId, startMillis))");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programmes_channelId_startMillis_endMillis "
                    + "ON epg_programmes(channelId, startMillis, endMillis)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programmes_feedId_startMillis "
                    + "ON epg_programmes(feedId, startMillis)");
        }
    };

    private static final Migration MIGRATION_14_15 = new Migration(14, 15) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Existing rows have no provider correction; preserve their current timing.
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchupCorrection TEXT NOT NULL DEFAULT ''");
        }
    };

    private static final Migration MIGRATION_15_16 = new Migration(15, 16) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Existing XMLTV rows have no verified provider archive ID.
            database.execSQL("ALTER TABLE epg_programmes ADD COLUMN catchupId TEXT NOT NULL DEFAULT ''");
        }
    };

    private static final Migration MIGRATION_16_17 = new Migration(16, 17) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Replay-only routes are stored independently from live backup_sources.
            database.execSQL("CREATE TABLE IF NOT EXISTS replay_routes ("
                    + "feedId TEXT NOT NULL, channelKey TEXT NOT NULL, sourceUrl TEXT NOT NULL, "
                    + "isp TEXT NOT NULL, bandwidth TEXT NOT NULL, videoFormat TEXT NOT NULL, "
                    + "audioFormat TEXT NOT NULL, timeshift TEXT NOT NULL, work TEXT NOT NULL, "
                    + "score INTEGER NOT NULL, fetchedAt INTEGER NOT NULL, "
                    + "PRIMARY KEY(feedId, channelKey, sourceUrl))");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_replay_routes_channelKey_score "
                    + "ON replay_routes(channelKey, score)");
        }
    };

    private static final Migration MIGRATION_17_18 = new Migration(17, 18) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Older replay feeds did not identify the provider EPG channel or
            // declare retention. Keep those rows stored but ineligible for playback.
            database.execSQL("ALTER TABLE replay_routes ADD COLUMN providerChannelId TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE replay_routes ADD COLUMN catchupDays TEXT NOT NULL DEFAULT ''");
        }
    };

    private static final Migration MIGRATION_18_19 = new Migration(18, 19) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Replay-only provider identity is queried independently from its display alias.
            database.execSQL("CREATE INDEX IF NOT EXISTS "
                    + "index_replay_routes_providerChannelId_score "
                    + "ON replay_routes(providerChannelId, score)");
        }
    };

    private RoomDatabaseProvider() {}

    public static AppDatabase get(Context context) {
        AppDatabase local = instance;
        if (local == null) {
            synchronized (RoomDatabaseProvider.class) {
                local = instance;
                if (local == null) {
                    local = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            "mytv_catalogue_clean_v1.db"
                    ).addMigrations(MIGRATION_6_7,MIGRATION_7_8,MIGRATION_8_9,MIGRATION_9_10,MIGRATION_10_11,MIGRATION_11_12,MIGRATION_12_13,MIGRATION_13_14,MIGRATION_14_15,MIGRATION_15_16,MIGRATION_16_17,MIGRATION_17_18,MIGRATION_18_19).build();
                    instance = local;
                }
            }
        }
        return local;
    }

    /**
     * Compatibility alias: regional catalogues are scope-filtered views of the
     * one authoritative catalogue database. Never create a second SQLite store.
     */
    @Deprecated
    public static AppDatabase getChina(Context context) {
        return get(context);
    }

    /** Compatibility alias for the single authoritative catalogue database. */
    @Deprecated
    public static AppDatabase getInternational(Context context) {
        return get(context);
    }
}
