package com.findyourtrain.app.data.towers.cache

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Independently updated dynamic tower snapshot. Kept outside towers.db because
 * DatabaseUpdater atomically replaces the bundled route-offset catalogue.
 */
@Database(
    entities = [VerifiedTowerCacheEntity::class],
    version = 1,
    exportSchema = false
)
abstract class VerifiedTowerCacheDatabase : RoomDatabase() {
    abstract fun dao(): VerifiedTowerCacheDao

    companion object {
        const val DB_NAME = "verified_towers_cache.db"

        @Volatile
        private var instance: VerifiedTowerCacheDatabase? = null

        fun getInstance(context: Context): VerifiedTowerCacheDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    VerifiedTowerCacheDatabase::class.java,
                    DB_NAME
                ).build().also { instance = it }
            }
    }
}
