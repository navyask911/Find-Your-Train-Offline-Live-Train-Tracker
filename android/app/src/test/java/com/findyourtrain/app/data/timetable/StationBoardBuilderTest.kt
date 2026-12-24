package com.findyourtrain.app.data.timetable

import java.io.File
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationBoardBuilderTest {

    @Test
    fun sortsUpcomingDeparturesChronologicallyWithinSixHourWindow() {
        val rows = StationBoardBuilder.build(
            departures = listOf(
                departure(trainNo = 12603, departureMin = 13 * 60),
                departure(trainNo = 12627, departureMin = 11 * 60),
                departure(trainNo = 12617, departureMin = 12 * 60)
            ),
            now = LocalTime.of(10, 0)
        )

        assertEquals(listOf(12627, 12617, 12603), rows.map { it.trainNo })
        assertEquals(listOf(60, 120, 180), rows.map { it.minutesUntilDeparture })
    }

    @Test
    fun wrapsAcrossMidnightAndKeepsNextDeparturesInChronologicalOrder() {
        val rows = StationBoardBuilder.build(
            departures = listOf(
                departure(trainNo = 12603, departureMin = 60),
                departure(trainNo = 12627, departureMin = 23 * 60 + 45),
                departure(trainNo = 12617, departureMin = 15)
            ),
            now = LocalTime.of(23, 30)
        )

        assertEquals(listOf(12627, 12617, 12603), rows.map { it.trainNo })
        assertEquals(listOf(15, 45, 90), rows.map { it.minutesUntilDeparture })
        assertEquals(LocalTime.of(0, 15), rows[1].departureTime)
    }

    @Test
    fun overlayPatchTimingAndPlatformHintAreRetainedOnBoardRow() {
        val overlayFile = File.createTempFile("station-board-patch", ".json")
        try {
            overlayFile.writeText(
                """
                {
                  "schema_version": 1,
                  "patch_version": "1.1.0",
                  "source": "datameet",
                  "patches": [{
                    "train_no": 12627,
                    "stop_seq": 4,
                    "station_code": "SBC",
                    "departure_min": 630,
                    "platform_hint": "5"
                  }]
                }
                """.trimIndent(),
                Charsets.UTF_8
            )
            val overlay = TimetablePatchOverlay.load(overlayFile)
            val patched = overlay.applyToStationDeparture(
                departure(
                    trainNo = 12627,
                    stopSeq = 4,
                    departureMin = 600,
                    platformHint = "1"
                )
            )

            val row = StationBoardBuilder.build(
                departures = listOf(patched),
                now = LocalTime.of(10, 0)
            ).single()

            assertEquals(630, row.departureMin)
            assertEquals(LocalTime.of(10, 30), row.departureTime)
            assertEquals("5", row.platformHint)
        } finally {
            overlayFile.delete()
        }
    }

    @Test
    fun emptyInputAndNoDepartureInsideWindowReturnEmptyList() {
        assertTrue(
            StationBoardBuilder.build(
                departures = emptyList(),
                now = LocalTime.of(8, 0)
            ).isEmpty()
        )
        val outsideWindow = listOf(departure(trainNo = 12627, departureMin = 15 * 60))
        assertTrue(
            StationBoardBuilder.build(
                departures = outsideWindow,
                now = LocalTime.of(8, 0)
            ).isEmpty()
        )
    }

    @Test
    fun capsBoardAtTwentyRows() {
        val departures = (1..30).map { offset ->
            departure(trainNo = 12000 + offset, departureMin = 9 * 60 + offset)
        }

        val rows = StationBoardBuilder.build(departures, LocalTime.of(9, 0))

        assertEquals(20, rows.size)
    }

    private fun departure(
        trainNo: Int,
        departureMin: Int,
        stopSeq: Int = 2,
        platformHint: String? = "2",
        platformNo: String? = null
    ) = StationDepartureCandidate(
        trainNo = trainNo,
        trainName = "Express $trainNo",
        trainType = "EXP",
        stopSeq = stopSeq,
        stationCode = "SBC",
        stationName = "KSR Bengaluru",
        arrivalMin = departureMin - 5,
        departureMin = departureMin,
        platformHint = platformHint,
        platformNo = platformNo
    )
}
