package com.findyourtrain.app.data.user

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local Read/Write database (user_data.db).
 * NEVER overwritten or cleared during remote delta DB updates.
 * Saved PNRs, recent searches, active live train searches, and learned tower codes
 * remain on-device and are excluded from analytics/cloud sync. The Supabase client never receives this DB.
 */
@Database(
    entities = [
        SavedPnrEntity::class,
        RecentSearchEntity::class,
        SavedLiveTrainEntity::class,
        LearnedTowerEntity::class,
        TrainObservationEntity::class,
        MissingTrainQueueEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class UserDataDatabase : RoomDatabase() {
    abstract fun dao(): UserDataDao

    companion object {
        const val DB_NAME = "user_data.db"
        const val ARCHIVE_THRESHOLD_MS = 48L * 3_600_000L

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_live_trains` (
                        `train_no` INTEGER NOT NULL,
                        `added_at` INTEGER NOT NULL,
                        `last_opened_at` INTEGER NOT NULL,
                        `is_completed` INTEGER NOT NULL,
                        PRIMARY KEY(`train_no`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learned_towers` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `cell_id` INTEGER NOT NULL,
                        `lac` INTEGER NOT NULL,
                        `mnc` INTEGER NOT NULL,
                        `mcc` INTEGER NOT NULL,
                        `lat` REAL,
                        `lon` REAL,
                        `accuracy_m` REAL,
                        `first_seen_ms` INTEGER NOT NULL,
                        `last_seen_ms` INTEGER NOT NULL,
                        `seen_count` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `idx_learned_towers_identity` " +
                        "ON `learned_towers` (`cell_id`, `lac`, `mnc`, `mcc`)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_learned_towers_cell_lac` " +
                        "ON `learned_towers` (`cell_id`, `lac`)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS train_observations (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        train_no INTEGER NOT NULL,
                        station_code TEXT NOT NULL,
                        stop_sequence INTEGER NOT NULL,
                        observed_arrival_ms INTEGER,
                        observed_departure_ms INTEGER,
                        source TEXT NOT NULL,
                        confidence_score REAL NOT NULL,
                        recorded_at_ms INTEGER NOT NULL,
                        days_of_run INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_train_observations_stop " +
                        "ON train_observations(train_no, station_code, stop_sequence)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_train_observations_days " +
                        "ON train_observations(train_no, days_of_run)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_train_observations_recorded " +
                        "ON train_observations(recorded_at_ms)"
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE train_observations ADD COLUMN arrival_delay_minutes INTEGER")
                database.execSQL("ALTER TABLE train_observations ADD COLUMN departure_delay_minutes INTEGER")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS missing_train_queue (
                        train_no INTEGER NOT NULL PRIMARY KEY,
                        origin_station_code TEXT,
                        nearby_station_code TEXT,
                        source TEXT NOT NULL,
                        status TEXT NOT NULL,
                        recorded_at_ms INTEGER NOT NULL,
                        updated_at_ms INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_missing_train_queue_status " +
                        "ON missing_train_queue(status, recorded_at_ms)"
                )
            }
        }

        @Volatile
        private var INSTANCE: UserDataDatabase? = null

        fun getInstance(context: Context): UserDataDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    UserDataDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
