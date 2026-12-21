package com.findyourtrain.app.data.towers

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CellTowerEntity::class],
    version = 1,
    exportSchema = false
)
abstract class TowersDatabase : RoomDatabase() {
    abstract fun dao(): TowersDao

    companion object {
        const val DB_NAME = "towers.db"

        @Volatile
        private var INSTANCE: TowersDatabase? = null

        fun getInstance(context: Context): TowersDatabase {
            // Pre-bundled assets/towers.db is copied on first launch by
            // DatabaseUpdater.ensureBundledDatabasesInstalled() before Room opens.
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TowersDatabase::class.java,
                    DB_NAME
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }

        // Safely closes Room before DatabaseUpdater replaces towers.db atomically
        fun closeAndReset() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
