package com.palmclaw.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppDatabaseFamilyMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val databaseName = "family-migration-test.db"

    @After fun tearDown() { context.deleteDatabase(databaseName) }

    @Test fun migration6To7CreatesFamilyTablesWithoutAssigningLegacyOwner() {
        context.deleteDatabase(databaseName)
        val file = context.getDatabasePath(databaseName)
        val sqlite = SQLiteDatabase.openOrCreateDatabase(file, null)
        sqlite.execSQL("CREATE TABLE sessions (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId TEXT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, createdAt INTEGER NOT NULL, toolCallJson TEXT, toolResultJson TEXT, attachmentsJson TEXT)")
        sqlite.execSQL("CREATE INDEX index_messages_sessionId_createdAt ON messages(sessionId, createdAt)")
        sqlite.execSQL("INSERT INTO sessions VALUES ('local','Chat',1,2)")
        sqlite.execSQL("INSERT INTO messages (id,sessionId,role,content,createdAt) VALUES (1,'local','user','hello',2)")
        sqlite.version = 6
        sqlite.close()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9
            ).build()
        db.openHelper.writableDatabase.close()
        db.close()

        val migrated = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        migrated.rawQuery("SELECT ownerMemberId FROM sessions WHERE id='local'", null).use {
            assertTrue(it.moveToFirst()); assertTrue(it.isNull(0))
        }
        migrated.rawQuery("SELECT count(*) FROM family_members", null).use {
            assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0))
        }
        migrated.rawQuery("SELECT count(*) FROM pragma_table_info('family_members') WHERE name='relationshipLabel'", null).use {
            assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0))
        }
        migrated.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='companion_profile_versions'", null).use {
            assertTrue(it.moveToFirst()); assertEquals("companion_profile_versions", it.getString(0))
        }
        migrated.close()
    }
}
