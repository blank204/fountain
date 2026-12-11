package com.fountain.launcher.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local Room database. All data is on-device — no accounts, no network (spec §1).
 *
 * Schema v3 shipped on Play, so every later version needs a real [Migration] in
 * [MIGRATIONS]: the destructive fallback would wipe users' gated apps and rules.
 */
@Database(
    entities = [
        GatedApp::class,
        SessionEntity::class,
        NotificationRuleEntity::class,
        CapturedNotificationEntity::class,
        PauseRuleEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class FountainDatabase : RoomDatabase() {
    abstract fun gatedAppDao(): GatedAppDao
    abstract fun sessionDao(): SessionDao
    abstract fun notificationRuleDao(): NotificationRuleDao
    abstract fun capturedNotificationDao(): CapturedNotificationDao
    abstract fun pauseRuleDao(): PauseRuleDao

    companion object {
        @Volatile
        private var instance: FountainDatabase? = null

        fun get(context: Context): FountainDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FountainDatabase::class.java,
                    "fountain.db",
                )
                    .addMigrations(*MIGRATIONS)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }

        /** v4: captured notifications record their system key, unique, for de-duplication. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE captured_notifications ADD COLUMN notificationKey TEXT")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_captured_notifications_notificationKey " +
                        "ON captured_notifications (notificationKey)"
                )
            }
        }

        /** v5: sessions record real last use and the reopen streak; per-app pause rules. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN lastUsedEpochMs INTEGER")
                db.execSQL("ALTER TABLE sessions ADD COLUMN reopenStreak INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pause_rules` (`packageName` TEXT NOT NULL, " +
                        "`pauseSeconds` INTEGER, `grows` INTEGER, PRIMARY KEY(`packageName`))"
                )
            }
        }

        private val MIGRATIONS = arrayOf(MIGRATION_3_4, MIGRATION_4_5)
    }
}
