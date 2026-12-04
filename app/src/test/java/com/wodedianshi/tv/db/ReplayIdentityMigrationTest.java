package com.wodedianshi.tv.db;

import android.content.Context;
import android.database.Cursor;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Verifies the two replay-identity migrations preserve legacy rows without guessing identity. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
public class ReplayIdentityMigrationTest {
    private static final String DATABASE = "replay-identity-migration-test.db";

    @Test public void legacyRowsRemainUnassignedAcrossReplayIdentityMigrations() {
        Context context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DATABASE);
        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                        .name(DATABASE)
                        .callback(new SupportSQLiteOpenHelper.Callback(1) {
                            @Override public void onCreate(SupportSQLiteDatabase db) {
                                db.execSQL("CREATE TABLE backup_sources ("
                                        + "channelId TEXT NOT NULL, url TEXT NOT NULL, "
                                        + "priority INTEGER NOT NULL, scopesJson TEXT NOT NULL, "
                                        + "PRIMARY KEY(channelId,url))");
                                db.execSQL("CREATE TABLE replay_provider_capabilities ("
                                        + "providerId TEXT NOT NULL, channelId TEXT NOT NULL, "
                                        + "resolverId TEXT NOT NULL, retentionMillis INTEGER NOT NULL, "
                                        + "enabled INTEGER NOT NULL, priority INTEGER NOT NULL, "
                                        + "updatedAtMillis INTEGER NOT NULL, PRIMARY KEY(providerId,channelId))");
                                db.execSQL("INSERT INTO backup_sources "
                                        + "(channelId,url,priority,scopesJson) VALUES "
                                        + "('legacy-channel','https://legacy.example/live.m3u8',3,'[]')");
                                db.execSQL("INSERT INTO replay_provider_capabilities "
                                        + "(providerId,channelId,resolverId,retentionMillis,enabled,priority,updatedAtMillis) "
                                        + "VALUES ('legacy-epg','legacy-channel','m3u-catchup-template',"
                                        + "604800000,1,2,1234)");
                            }
                            @Override public void onUpgrade(SupportSQLiteDatabase db, int oldVersion,
                                    int newVersion) {}
                        }).build());

        try {
            SupportSQLiteDatabase db = helper.getWritableDatabase();
            RoomDatabaseProvider.MIGRATION_16_17.migrate(db);
            RoomDatabaseProvider.MIGRATION_17_18.migrate(db);
            RoomDatabaseProvider.MIGRATION_18_19.migrate(db);

            Cursor source = db.query("SELECT channelId,url,priority,catchup,catchupSource,"
                    + "catchupDays,playlistSourceId FROM backup_sources");
            try {
                assertTrue(source.moveToFirst());
                assertEquals("legacy-channel", source.getString(0));
                assertEquals("https://legacy.example/live.m3u8", source.getString(1));
                assertEquals(3, source.getInt(2));
                assertEquals("", source.getString(3));
                assertEquals("", source.getString(4));
                assertEquals("", source.getString(5));
                assertEquals("", source.getString(6));
                assertFalse(source.moveToNext());
            } finally {
                source.close();
            }

            Cursor capability = db.query("SELECT providerId,channelId,resolverId,"
                    + "retentionMillis,enabled,priority,updatedAtMillis,playlistSourceId "
                    + "FROM replay_provider_capabilities");
            try {
                assertTrue(capability.moveToFirst());
                assertEquals("legacy-epg", capability.getString(0));
                assertEquals("legacy-channel", capability.getString(1));
                assertEquals("m3u-catchup-template", capability.getString(2));
                assertEquals(604800000L, capability.getLong(3));
                assertEquals(1, capability.getInt(4));
                assertEquals(2, capability.getInt(5));
                assertEquals(1234L, capability.getLong(6));
                assertEquals("", capability.getString(7));
                assertFalse(capability.moveToNext());
            } finally {
                capability.close();
            }
        } finally {
            helper.close();
            context.deleteDatabase(DATABASE);
        }
    }
}
