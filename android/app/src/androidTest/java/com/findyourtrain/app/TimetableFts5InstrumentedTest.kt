package com.findyourtrain.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.findyourtrain.app.core.updater.DatabaseUpdater
import com.findyourtrain.app.data.timetable.StationRepository
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.towers.TowersDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimetableFts5InstrumentedTest {

    @Test
    fun bundledSqliteOpensTimetableAndExecutesFts5Query() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences(DatabaseUpdater.PREFS_NAME, Context.MODE_PRIVATE)
        preferences.edit()
            .putInt(DatabaseUpdater.KEY_TIMETABLE_VER, DatabaseUpdater.BUNDLED_VERSION - 1)
            .putInt(DatabaseUpdater.KEY_TOWERS_VER, DatabaseUpdater.BUNDLED_VERSION - 1)
            .commit()

        // Simulate a previously installed small/stale database: the next APK
        // must refresh it from the newer real-data assets even while offline.
        val staleTimetable = context.getDatabasePath(TimetableDatabase.DB_NAME)
        val staleTowers = context.getDatabasePath(TowersDatabase.DB_NAME)
        staleTimetable.parentFile?.mkdirs()
        staleTimetable.writeText("stale timetable")
        staleTowers.writeText("stale towers")

        DatabaseUpdater(context).ensureBundledDatabasesInstalled()
        assertTrue("The stale timetable should be replaced by the full asset.", staleTimetable.length() > 1_000_000L)
        assertTrue("The stale tower DB should be replaced by the real asset.", staleTowers.length() > 1_000_000L)
        val database = TimetableDatabase.getInstance(context)

        try {
            assertTrue(
                "The bundled timetable should contain the real India station directory.",
                database.dao().countStations() >= 1_000
            )
            assertTrue(
                "The bundled timetable should contain DataMeet train records.",
                database.dao().countTrains() >= 1_000
            )
            val firstStation = database.dao().getAllStations().firstOrNull()
            assertFalse("The bundled timetable should contain at least one station.", firstStation == null)

            val matchingStations = database.dao().searchStationsFts(firstStation!!.code.lowercase(), limit = 8)
            assertTrue(
                "FTS5 should return the station by its indexed code.",
                matchingStations.any { it.id == firstStation.id }
            )

            val tumSuggestions = StationRepository(database.dao()).searchStations("TUM")
            assertTrue(
                "TUM should suggest the real TK / Tumkur / Tumakuru station row.",
                tumSuggestions.any {
                    it.code.equals("TK", ignoreCase = true) ||
                        it.name.contains("tum", ignoreCase = true)
                }
            )
        } finally {
            TimetableDatabase.closeAndReset()
        }
    }
}
