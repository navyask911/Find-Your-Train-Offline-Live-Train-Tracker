package com.findyourtrain.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.findyourtrain.app.core.updater.DatabaseUpdater
import com.findyourtrain.app.data.timetable.TimetableDatabase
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
        DatabaseUpdater(context).ensureBundledDatabasesInstalled()
        val database = TimetableDatabase.getInstance(context)

        try {
            val firstStation = database.dao().getAllStations().firstOrNull()
            assertFalse("The bundled timetable should contain at least one station.", firstStation == null)

            val matchingStations = database.dao().searchStationsFts(firstStation!!.code, limit = 8)
            assertTrue(
                "FTS5 should return the station by its indexed code.",
                matchingStations.any { it.id == firstStation.id }
            )
        } finally {
            TimetableDatabase.closeAndReset()
        }
    }
}
