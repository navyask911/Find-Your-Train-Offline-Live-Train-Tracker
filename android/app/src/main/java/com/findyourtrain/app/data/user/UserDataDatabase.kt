package com.findyourtrain.app.data.user

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local Read/Write database (user_data.db).
 * NEVER overwritten or cleared during remote delta DB updates.
 * All saved_pnrs remain strictly on-device and are excluded from analytics/cloud sync.
 */
@Database(
    entities = [
        SavedPnrEntity::class,
        RecentSearchEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class UserDataDatabase : RoomDatabase() {
    abstract fun dao(): UserDataDao

    companion object {
        const val DB_NAME = "user_data.db"
        const val ARCHIVE_THRESHOLD_MS = 48L * 3_600_000L

        @Volatile
        private var INSTANCE: UserDataDatabase? = null

        fun getInstance(context: Context): UserDataDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    UserDataDatabase::class.java,
                    DB_NAME
                )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
