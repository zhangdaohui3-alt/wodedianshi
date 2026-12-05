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

    private static final Migration MIGRATION_14_15 = new Migration(14, 15) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS vod_catalog_items ("
                + "catalogId TEXT NOT NULL, title TEXT NOT NULL, normalizedTitle TEXT NOT NULL, "
                + "mediaType TEXT NOT NULL, releaseYear INTEGER NOT NULL, poster TEXT NOT NULL, "
                + "remarks TEXT NOT NULL, area TEXT NOT NULL, category TEXT NOT NULL, content TEXT NOT NULL, "
                + "firstSeenAtMillis INTEGER NOT NULL, lastSeenAtMillis INTEGER NOT NULL, PRIMARY KEY(catalogId))");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_catalog_items_normalizedTitle_releaseYear "
                + "ON vod_catalog_items(normalizedTitle,releaseYear)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_catalog_items_mediaType_releaseYear "
                + "ON vod_catalog_items(mediaType,releaseYear)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_catalog_items_lastSeenAtMillis "
                + "ON vod_catalog_items(lastSeenAtMillis)");

            database.execSQL("CREATE TABLE IF NOT EXISTS vod_catalog_source_items ("
                + "catalogId TEXT NOT NULL, sourceId TEXT NOT NULL, sourceItemId TEXT NOT NULL, "
                + "sourceTitle TEXT NOT NULL, lastSeenAtMillis INTEGER NOT NULL, "
                + "PRIMARY KEY(catalogId,sourceId,sourceItemId), "
                + "FOREIGN KEY(catalogId) REFERENCES vod_catalog_items(catalogId) ON DELETE CASCADE, "
                + "FOREIGN KEY(sourceId) REFERENCES vod_sources(sourceId) ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_catalog_source_items_sourceId_sourceItemId "
                + "ON vod_catalog_source_items(sourceId,sourceItemId)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_catalog_source_items_catalogId "
                + "ON vod_catalog_source_items(catalogId)");

            database.execSQL("CREATE TABLE IF NOT EXISTS vod_playback_lines ("
                + "lineId TEXT NOT NULL, catalogId TEXT NOT NULL, sourceId TEXT NOT NULL, "
                + "sourceItemId TEXT NOT NULL, lineName TEXT NOT NULL, lineOrder INTEGER NOT NULL, "
                + "updatedAtMillis INTEGER NOT NULL, PRIMARY KEY(lineId), "
                + "FOREIGN KEY(catalogId) REFERENCES vod_catalog_items(catalogId) ON DELETE CASCADE, "
                + "FOREIGN KEY(sourceId) REFERENCES vod_sources(sourceId) ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_playback_lines_catalogId_lineOrder "
                + "ON vod_playback_lines(catalogId,lineOrder)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_playback_lines_sourceId_sourceItemId "
                + "ON vod_playback_lines(sourceId,sourceItemId)");

            database.execSQL("CREATE TABLE IF NOT EXISTS vod_playback_episodes ("
                + "episodeId TEXT NOT NULL, lineId TEXT NOT NULL, episodeName TEXT NOT NULL, "
                + "playbackUrl TEXT NOT NULL, episodeOrder INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL, "
                + "PRIMARY KEY(episodeId), FOREIGN KEY(lineId) REFERENCES vod_playback_lines(lineId) ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_vod_playback_episodes_lineId_episodeOrder "
                + "ON vod_playback_episodes(lineId,episodeOrder)");
        }
    };

    private static final Migration MIGRATION_15_16 = new Migration(15, 16) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS replay_provider_capabilities ("
                + "providerId TEXT NOT NULL, channelId TEXT NOT NULL, resolverId TEXT NOT NULL, "
                + "retentionMillis INTEGER NOT NULL, enabled INTEGER NOT NULL, priority INTEGER NOT NULL, "
                + "updatedAtMillis INTEGER NOT NULL, PRIMARY KEY(providerId,channelId))");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_replay_provider_capabilities_enabled_priority "
                + "ON replay_provider_capabilities(enabled,priority)");
        }
    };

    static final Migration MIGRATION_16_17 = new Migration(16, 17) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchup TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchupSource TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchupDays TEXT NOT NULL DEFAULT ''");
        }
    };

    static final Migration MIGRATION_17_18 = new Migration(17, 18) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Existing rows intentionally remain unknown; never infer feed identity
            // from URL, source order, display name or catalogue scope.
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN playlistSourceId TEXT NOT NULL DEFAULT ''");
        }
    };

    static final Migration MIGRATION_18_19 = new Migration(18, 19) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Legacy EPG capability rows have no proven M3U feed association.
            database.execSQL("ALTER TABLE replay_provider_capabilities ADD COLUMN playlistSourceId TEXT NOT NULL DEFAULT ''");
        }
    };

    static final Migration MIGRATION_19_20 = new Migration(19, 20) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE backup_sources ADD COLUMN catchupCorrection TEXT NOT NULL DEFAULT ''");
        }
    };

    private static final Migration MIGRATION_20_21 = new Migration(20, 21) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            // Retire the unused movie catalogue while preserving the live EPG/replay schema.
            database.execSQL("DROP TABLE IF EXISTS vod_playback_episodes");
            database.execSQL("DROP TABLE IF EXISTS vod_playback_lines");
            database.execSQL("DROP TABLE IF EXISTS vod_catalog_source_items");
            database.execSQL("DROP TABLE IF EXISTS vod_catalog_items");
            database.execSQL("DROP TABLE IF EXISTS vod_sources");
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
                    ).addMigrations(MIGRATION_6_7,MIGRATION_7_8,MIGRATION_8_9,MIGRATION_9_10,MIGRATION_10_11,MIGRATION_11_12,MIGRATION_12_13,MIGRATION_13_14,MIGRATION_14_15,MIGRATION_15_16,MIGRATION_16_17,MIGRATION_17_18,MIGRATION_18_19,MIGRATION_19_20,MIGRATION_20_21).build();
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
