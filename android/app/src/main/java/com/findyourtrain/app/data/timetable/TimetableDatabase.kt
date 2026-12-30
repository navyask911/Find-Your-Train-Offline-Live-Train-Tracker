package com.findyourtrain.app.data.timetable

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        StationEntity::class,
        TrainEntity::class,
        TrainAliasEntity::class,
        ScheduleStopEntity::class,
        CoachLayoutEntity::class,
        PlatformDataEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class TimetableDatabase : RoomDatabase() {
    abstract fun dao(): TimetableDao

    companion object {
        const val DB_NAME = "timetable.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE trains ADD COLUMN previous_train_no INTEGER")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS train_aliases (
                        alias_train_no INTEGER NOT NULL PRIMARY KEY,
                        canonical_train_no INTEGER NOT NULL,
                        effective_from TEXT,
                        effective_to TEXT,
                        source_url TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_train_aliases_canonical " +
                        "ON train_aliases(canonical_train_no)"
                )
            }
        }

        @Volatile
        private var INSTANCE: TimetableDatabase? = null

        fun getInstance(context: Context): TimetableDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): TimetableDatabase {
            val builder = Room.databaseBuilder(context, TimetableDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2)
                .addCallback(object : Callback() {
                    override fun onCreate(connection: SQLiteConnection) {
                        super.onCreate(connection)
                        createFts5Table(connection)
                    }

                    override fun onOpen(connection: SQLiteConnection) {
                        super.onOpen(connection)
                        // Ensure FTS5 virtual table exists after delta DB swap
                        createFts5Table(connection)
                    }
                })

            // Android's framework SQLite does not guarantee FTS5. The bundled driver
            // ships a consistent SQLite build with FTS5 enabled for every supported device.
            // Pre-bundled assets/timetable.db is installed before Room opens; database
            // updates continue to replace only this read-mostly database atomically.
            return builder
                .setDriver(BundledSQLiteDriver())
                .build()
        }

        private fun createFts5Table(connection: SQLiteConnection) {
            connection.prepare(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS stations_fts
                USING fts5(code, name, content='stations', content_rowid='id')
                """.trimIndent()
            ).use { it.step() }
            connection.prepare(
                """
                CREATE TRIGGER IF NOT EXISTS stations_ai AFTER INSERT ON stations BEGIN
                    INSERT INTO stations_fts(rowid, code, name) VALUES (new.id, new.code, new.name);
                END
                """.trimIndent()
            ).use { it.step() }

            // The bundled timetable uses an external-content FTS5 index. Rebuild on
            // open so an absent or stale index cannot silently hide existing stations.
            connection.prepare(
                "INSERT INTO stations_fts(stations_fts) VALUES('rebuild')"
            ).use { it.step() }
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
