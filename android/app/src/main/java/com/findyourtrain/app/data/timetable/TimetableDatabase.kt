package com.findyourtrain.app.data.timetable

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        StationEntity::class,
        TrainEntity::class,
        ScheduleStopEntity::class,
        CoachLayoutEntity::class,
        PlatformDataEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class TimetableDatabase : RoomDatabase() {
    abstract fun dao(): TimetableDao

    companion object {
        const val DB_NAME = "timetable.db"

        @Volatile
        private var INSTANCE: TimetableDatabase? = null

        fun getInstance(context: Context): TimetableDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): TimetableDatabase {
            val builder = Room.databaseBuilder(context, TimetableDatabase::class.java, DB_NAME)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        createFts5Table(db)
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        // Ensure FTS5 virtual table exists after delta DB swap
                        createFts5Table(db)
                    }
                })
                .fallbackToDestructiveMigration()

            // Pre-bundled assets/timetable.db is installed on first launch by
            // DatabaseUpdater.ensureBundledDatabasesInstalled() before Room opens,
            // keeping atomic .db.gz delta swaps conflict-free.
            return builder.build()
        }

        private fun createFts5Table(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS stations_fts
                USING fts5(code, name, content='stations', content_rowid='id')
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS stations_ai AFTER INSERT ON stations BEGIN
                    INSERT INTO stations_fts(rowid, code, name) VALUES (new.id, new.code, new.name);
                END
                """.trimIndent()
            )
        }

        // Safely closes Room before DatabaseUpdater replaces timetable.db atomically
        fun closeAndReset() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
