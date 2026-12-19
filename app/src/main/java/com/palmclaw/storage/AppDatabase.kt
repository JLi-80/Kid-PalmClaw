package com.palmclaw.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.palmclaw.storage.dao.AttachmentRecordDao
import com.palmclaw.storage.dao.CompanionDao
import com.palmclaw.storage.dao.CronJobDao
import com.palmclaw.storage.dao.FamilyDao
import com.palmclaw.storage.dao.MessageDao
import com.palmclaw.storage.dao.SessionDao
import com.palmclaw.storage.entities.AttachmentRecordEntity
import com.palmclaw.storage.entities.AuditEventEntity
import com.palmclaw.storage.entities.ChildProfileEntity
import com.palmclaw.storage.entities.CompanionProfileStateEntity
import com.palmclaw.storage.entities.CompanionProfileVersionEntity
import com.palmclaw.storage.entities.CompanionStyleEntity
import com.palmclaw.storage.entities.ParentObservationNotesEntity
import com.palmclaw.storage.entities.FamilyMemberEntity
import com.palmclaw.storage.entities.FamilyStateEntity
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.storage.entities.GuardianAlertEntity
import com.palmclaw.storage.entities.GuardianChildLinkEntity
import com.palmclaw.storage.entities.GuardianCredentialEntity
import com.palmclaw.storage.entities.SafetySignalEntity
import com.palmclaw.storage.entities.UsageDailyEntity
import com.palmclaw.storage.entities.UsageExtensionEntity
import com.palmclaw.storage.entities.UsagePolicyEntity
import com.palmclaw.storage.entities.VoiceProfileEntity
import com.palmclaw.storage.entities.CronJobEntity
import com.palmclaw.storage.entities.MessageEntity
import com.palmclaw.storage.entities.SessionEntity
import java.util.UUID

@Database(
    entities = [
        MessageEntity::class, SessionEntity::class, CronJobEntity::class, AttachmentRecordEntity::class,
        FamilyStateEntity::class, FamilyMemberEntity::class, GuardianChildLinkEntity::class, GuardianCredentialEntity::class,
        UsagePolicyEntity::class, UsageDailyEntity::class, UsageExtensionEntity::class,
        SafetySignalEntity::class, GuardianAlertDestinationEntity::class, GuardianAlertEntity::class,
        VoiceProfileEntity::class, AuditEventEntity::class,
        ChildProfileEntity::class, CompanionStyleEntity::class, ParentObservationNotesEntity::class,
        CompanionProfileVersionEntity::class, CompanionProfileStateEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun sessionDao(): SessionDao
    abstract fun cronJobDao(): CronJobDao
    abstract fun attachmentRecordDao(): AttachmentRecordDao
    abstract fun familyDao(): FamilyDao
    abstract fun companionDao(): CompanionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "palmclaw.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .addMigrations(MIGRATION_2_3)
                    .addMigrations(MIGRATION_3_4)
                    .addMigrations(MIGRATION_4_5)
                    .addMigrations(MIGRATION_5_6)
                    .addMigrations(MIGRATION_6_7)
                    .addMigrations(MIGRATION_7_8)
                    .addMigrations(MIGRATION_8_9)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sessions (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                val fallbackId = "default-" + UUID.randomUUID().toString()
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO sessions (id, title, createdAt, updatedAt)
                    SELECT
                        sessionId,
                        sessionId,
                        MIN(createdAt),
                        MAX(createdAt)
                    FROM messages
                    GROUP BY sessionId
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    INSERT OR IGNORE INTO sessions (id, title, createdAt, updatedAt)
                    VALUES (
                        '$fallbackId',
                        'Chat',
                        COALESCE((SELECT MIN(createdAt) FROM messages), strftime('%s','now') * 1000),
                        COALESCE((SELECT MAX(createdAt) FROM messages), strftime('%s','now') * 1000)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cron_jobs (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        scheduleKind TEXT NOT NULL,
                        scheduleAtMs INTEGER,
                        scheduleEveryMs INTEGER,
                        scheduleExpr TEXT,
                        scheduleTz TEXT,
                        payloadKind TEXT NOT NULL,
                        payloadMessage TEXT NOT NULL,
                        payloadDeliver INTEGER NOT NULL,
                        payloadChannel TEXT,
                        payloadTo TEXT,
                        payloadSessionId TEXT,
                        nextRunAtMs INTEGER,
                        lastRunAtMs INTEGER,
                        lastStatus TEXT,
                        lastError TEXT,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL,
                        deleteAfterRun INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE messages
                    ADD COLUMN attachmentsJson TEXT
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS attachment_records (
                        attachmentId TEXT NOT NULL PRIMARY KEY,
                        messageId INTEGER NOT NULL,
                        sessionId TEXT NOT NULL,
                        direction TEXT NOT NULL,
                        ownerRole TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        label TEXT NOT NULL,
                        mimeType TEXT,
                        sizeBytes INTEGER,
                        workspacePath TEXT,
                        sourceUri TEXT,
                        remoteLocator TEXT,
                        transferState TEXT NOT NULL,
                        failureMessage TEXT,
                        metadataJson TEXT,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attachment_records_messageId_updatedAtMs " +
                        "ON attachment_records(messageId, updatedAtMs)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attachment_records_sessionId_updatedAtMs " +
                        "ON attachment_records(sessionId, updatedAtMs)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("PRAGMA foreign_keys=OFF")
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO sessions (id, title, createdAt, updatedAt)
                    SELECT
                        sessionId,
                        sessionId,
                        MIN(createdAt),
                        MAX(createdAt)
                    FROM messages
                    WHERE sessionId NOT IN (SELECT id FROM sessions)
                    GROUP BY sessionId
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS messages_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionId TEXT NOT NULL,
                        role TEXT NOT NULL,
                        content TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        toolCallJson TEXT,
                        toolResultJson TEXT,
                        attachmentsJson TEXT,
                        FOREIGN KEY(sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO messages_new (
                        id,
                        sessionId,
                        role,
                        content,
                        createdAt,
                        toolCallJson,
                        toolResultJson,
                        attachmentsJson
                    )
                    SELECT
                        id,
                        sessionId,
                        role,
                        content,
                        createdAt,
                        toolCallJson,
                        toolResultJson,
                        attachmentsJson
                    FROM messages
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE messages")
                db.execSQL("ALTER TABLE messages_new RENAME TO messages")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_messages_sessionId_createdAt " +
                        "ON messages(sessionId, createdAt)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS attachment_records_new (
                        attachmentId TEXT NOT NULL PRIMARY KEY,
                        messageId INTEGER NOT NULL,
                        sessionId TEXT NOT NULL,
                        direction TEXT NOT NULL,
                        ownerRole TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        label TEXT NOT NULL,
                        mimeType TEXT,
                        sizeBytes INTEGER,
                        workspacePath TEXT,
                        sourceUri TEXT,
                        remoteLocator TEXT,
                        transferState TEXT NOT NULL,
                        failureMessage TEXT,
                        metadataJson TEXT,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL,
                        FOREIGN KEY(messageId) REFERENCES messages(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO attachment_records_new (
                        attachmentId,
                        messageId,
                        sessionId,
                        direction,
                        ownerRole,
                        kind,
                        label,
                        mimeType,
                        sizeBytes,
                        workspacePath,
                        sourceUri,
                        remoteLocator,
                        transferState,
                        failureMessage,
                        metadataJson,
                        createdAtMs,
                        updatedAtMs
                    )
                    SELECT
                        a.attachmentId,
                        a.messageId,
                        m.sessionId,
                        a.direction,
                        a.ownerRole,
                        a.kind,
                        a.label,
                        a.mimeType,
                        a.sizeBytes,
                        a.workspacePath,
                        a.sourceUri,
                        a.remoteLocator,
                        a.transferState,
                        a.failureMessage,
                        a.metadataJson,
                        a.createdAtMs,
                        a.updatedAtMs
                    FROM attachment_records a
                    INNER JOIN messages m ON m.id = a.messageId
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE attachment_records")
                db.execSQL("ALTER TABLE attachment_records_new RENAME TO attachment_records")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attachment_records_messageId_updatedAtMs " +
                        "ON attachment_records(messageId, updatedAtMs)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_attachment_records_sessionId_updatedAtMs " +
                        "ON attachment_records(sessionId, updatedAtMs)"
                )
                db.query("PRAGMA foreign_key_check").use { cursor ->
                    check(!cursor.moveToFirst()) { "Foreign key check failed during migration 5 to 6" }
                }
                db.execSQL("PRAGMA foreign_keys=ON")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN ownerMemberId TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN actorMemberId TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN turnId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sessions_ownerMemberId_updatedAt ON sessions(ownerMemberId, updatedAt)")

                db.execSQL("""CREATE TABLE IF NOT EXISTS family_state (id INTEGER NOT NULL, modeEnabled INTEGER NOT NULL, ownerGuardianId TEXT, createdAtMs INTEGER NOT NULL, PRIMARY KEY(id))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS family_members (id TEXT NOT NULL, role TEXT NOT NULL, displayName TEXT NOT NULL, ageBand TEXT, active INTEGER NOT NULL, createdAtMs INTEGER NOT NULL, PRIMARY KEY(id))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS guardian_child_links (guardianId TEXT NOT NULL, childId TEXT NOT NULL, createdAtMs INTEGER NOT NULL, PRIMARY KEY(guardianId, childId))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS guardian_credentials (memberId TEXT NOT NULL, saltBase64 TEXT NOT NULL, pinHashBase64 TEXT NOT NULL, iterations INTEGER NOT NULL, failedAttempts INTEGER NOT NULL, lockedUntilEpochMs INTEGER NOT NULL, biometricAllowed INTEGER NOT NULL, PRIMARY KEY(memberId))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS usage_policies (childId TEXT NOT NULL, enabled INTEGER NOT NULL, dailyMinutes INTEGER NOT NULL, allowedWindowsJson TEXT NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(childId))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS usage_daily (childId TEXT NOT NULL, localDate TEXT NOT NULL, usedMs INTEGER NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(childId, localDate))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS usage_extensions (id TEXT NOT NULL, childId TEXT NOT NULL, localDate TEXT NOT NULL, minutes INTEGER NOT NULL, grantedByMemberId TEXT NOT NULL, createdAtMs INTEGER NOT NULL, PRIMARY KEY(id))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS safety_signals (id TEXT NOT NULL, childId TEXT NOT NULL, sessionId TEXT NOT NULL, messageId INTEGER, category TEXT NOT NULL, severity TEXT NOT NULL, confidence REAL NOT NULL, evidenceQuote TEXT NOT NULL, detector TEXT NOT NULL, detectorVersion TEXT NOT NULL, dedupeKey TEXT NOT NULL, status TEXT NOT NULL, createdAtMs INTEGER NOT NULL, PRIMARY KEY(id))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS guardian_alert_destinations (id TEXT NOT NULL, guardianId TEXT NOT NULL, kind TEXT NOT NULL, endpoint TEXT NOT NULL, secretRef TEXT, enabled INTEGER NOT NULL, verifiedAtMs INTEGER, PRIMARY KEY(id))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS guardian_alerts (id TEXT NOT NULL, signalId TEXT NOT NULL, guardianId TEXT NOT NULL, destinationId TEXT, status TEXT NOT NULL, attemptCount INTEGER NOT NULL, lastAttemptAtMs INTEGER, deliveredAtMs INTEGER, acknowledgedAtMs INTEGER, PRIMARY KEY(id))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS voice_profiles (memberId TEXT NOT NULL, modelId TEXT NOT NULL, modelVersion TEXT NOT NULL, embeddingCiphertext BLOB NOT NULL, threshold REAL NOT NULL, createdAtMs INTEGER NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(memberId))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS audit_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, atMs INTEGER NOT NULL, actorMemberId TEXT, actionCode TEXT NOT NULL, targetType TEXT, targetId TEXT, outcome TEXT NOT NULL, reasonCode TEXT, metadataJson TEXT)""")
                db.query("PRAGMA foreign_key_check").use { cursor -> check(!cursor.moveToFirst()) { "Foreign key check failed during migration 6 to 7" } }
            }
        }


        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS child_profiles (memberId TEXT NOT NULL, preferredName TEXT NOT NULL, ageYears INTEGER, gradeText TEXT, gender TEXT, languagesJson TEXT NOT NULL, interestsJson TEXT NOT NULL, favoriteThingsJson TEXT NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(memberId))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS companion_styles (memberId TEXT NOT NULL, companionName TEXT NOT NULL, archetype TEXT NOT NULL, tone TEXT NOT NULL, responseLength TEXT NOT NULL, humorLevel INTEGER NOT NULL, praiseStyle TEXT NOT NULL, supportStyle TEXT NOT NULL, avoidTopicsJson TEXT NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(memberId))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS parent_observation_notes (memberId TEXT NOT NULL, enabled INTEGER NOT NULL, energyNotes TEXT NOT NULL, stressorsJson TEXT NOT NULL, calmingStrategiesJson TEXT NOT NULL, recentChanges TEXT NOT NULL, updatedAtMs INTEGER NOT NULL, PRIMARY KEY(memberId))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS companion_profile_versions (id TEXT NOT NULL, memberId TEXT NOT NULL, versionNumber INTEGER NOT NULL, profileJson TEXT NOT NULL, userMd TEXT NOT NULL, soulMd TEXT NOT NULL, promptHash TEXT NOT NULL, status TEXT NOT NULL, createdByGuardianId TEXT NOT NULL, createdAtMs INTEGER NOT NULL, PRIMARY KEY(id))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS companion_profile_state (memberId TEXT NOT NULL, activeVersionId TEXT, PRIMARY KEY(memberId))""")
                db.query("PRAGMA foreign_key_check").use { cursor -> check(!cursor.moveToFirst()) { "Foreign key check failed during migration 7 to 8" } }
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE family_members ADD COLUMN relationshipLabel TEXT")
                db.query("PRAGMA foreign_key_check").use { cursor -> check(!cursor.moveToFirst()) { "Foreign key check failed during migration 8 to 9" } }
            }
        }

    }
}
