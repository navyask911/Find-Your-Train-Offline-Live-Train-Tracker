package com.findyourtrain.app.data.pings

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Separate from towers.db and user_data.db so catalogue refreshes can never
 * replace the pending opt-in ping queue or touch personal journey data.
 */
@Database(
    entities = [TrainPingOutboxEntity::class, TrainPingObservationStateEntity::class],
    version = 1,
    exportSchema = false
)
abstract class TrainPingDatabase : RoomDatabase() {
    abstract fun dao(): TrainPingDao

    companion object {
        const val DB_NAME = "train_ping_outbox.db"

        @Volatile
        private var instance: TrainPingDatabase? = null

        fun getInstance(context: Context): TrainPingDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TrainPingDatabase::class.java,
                    DB_NAME
                ).build().also { instance = it }
            }
    }
}
