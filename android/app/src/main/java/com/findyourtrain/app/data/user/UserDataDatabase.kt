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
 * Saved PNRs, recent searches, and active live train searches remain on-device and
 * are excluded from analytics/cloud sync. The Supabase client never receives this DB.
 */
@Database(
    entities = [
        SavedPnrEntity::class,
        RecentSearchEntity::class,
        SavedLiveTrainEntity::class
    ],
    version = 2,
    exportSchema = false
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

        @Volatile
        private var INSTANCE: UserDataDatabase? = null

        fun getInstance(context: Context): UserDataDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    UserDataDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
