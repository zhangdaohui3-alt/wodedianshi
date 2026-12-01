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
            database.execSQL("CREATE TABLE IF NOT EXISTS epg_programmes ("
                + "channelId TEXT NOT NULL, startMillis INTEGER NOT NULL, titleKey TEXT NOT NULL, "
                + "title TEXT NOT NULL, description TEXT NOT NULL, endMillis INTEGER NOT NULL, "
                + "updatedAtMillis INTEGER NOT NULL, PRIMARY KEY(channelId,startMillis,titleKey))");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programmes_channelId_startMillis_endMillis "
                + "ON epg_programmes(channelId,startMillis,endMillis)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programmes_endMillis "
                + "ON epg_programmes(endMillis)");
            database.execSQL("CREATE TABLE IF NOT EXISTS epg_provider_programme_ids ("
                + "providerId TEXT NOT NULL, channelId TEXT NOT NULL, startMillis INTEGER NOT NULL, "
                + "titleKey TEXT NOT NULL, programmeId TEXT NOT NULL, "
                + "PRIMARY KEY(providerId,channelId,startMillis,titleKey), "
                + "FOREIGN KEY(channelId,startMillis,titleKey) REFERENCES epg_programmes(channelId,startMillis,titleKey) "
                + "ON UPDATE NO ACTION ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_epg_provider_programme_ids_channelId_startMillis_titleKey "
                + "ON epg_provider_programme_ids(channelId,startMillis,titleKey)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_epg_provider_programme_ids_providerId_programmeId "
                + "ON epg_provider_programme_ids(providerId,programmeId)");
        }
    };

    private static final Migration MIGRATION_12_13 = new Migration(12, 13) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS epg_sources ("
                + "sourceId TEXT NOT NULL, displayName TEXT NOT NULL, sourceType TEXT NOT NULL, "
                + "sourceUri TEXT NOT NULL, timeZoneId TEXT NOT NULL, enabled INTEGER NOT NULL, "
                + "priority INTEGER NOT NULL, refreshIntervalMinutes INTEGER NOT NULL, "
                + "lastAttemptAtMillis INTEGER NOT NULL, lastSuccessAtMillis INTEGER NOT NULL, "
                + "lastError TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL, "
                + "PRIMARY KEY(sourceId))");
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_epg_sources_sourceUri ON epg_sources(sourceUri)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_epg_sources_enabled_priority ON epg_sources(enabled,priority)");
        }
    };

    private static final Migration MIGRATION_13_14 = new Migration(13, 14) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS vod_sources ("
                + "sourceId TEXT NOT NULL, displayName TEXT NOT NULL, sourceKind TEXT NOT NULL, "
                + "endpoint TEXT NOT NULL, sourceKey TEXT NOT NULL, enabled INTEGER NOT NULL, "
                + "searchable INTEGER NOT NULL, quickSearch INTEGER NOT NULL, filterable INTEGER NOT NULL, "
                + "categories TEXT NOT NULL, playUrl TEXT NOT NULL, priority INTEGER NOT NULL, "
                + "createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL, "
                + "lastAttemptAtMillis INTEGER NOT NULL, lastSuccessAtMillis INTEGER NOT NULL, "
                + "consecutiveFailures INTEGER NOT NULL, cooldownUntilMillis INTEGER NOT NULL, "
                + "lastError TEXT NOT NULL, PRIMARY KEY(sourceId))");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_sources_enabled_priority_displayName "
                + "ON vod_sources(enabled,priority,displayName)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_sources_sourceKind_enabled "
                + "ON vod_sources(sourceKind,enabled)");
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
                    ).addMigrations(MIGRATION_6_7,MIGRATION_7_8,MIGRATION_8_9,MIGRATION_9_10,MIGRATION_10_11,MIGRATION_11_12,MIGRATION_12_13,MIGRATION_13_14).build();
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
