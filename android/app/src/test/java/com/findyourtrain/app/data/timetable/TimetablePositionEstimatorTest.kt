package com.findyourtrain.app.data.timetable

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TimetablePositionEstimatorTest {
    @Test
    fun midJourneyEstimateUsesStopSequenceInsteadOfNonMonotonicDistanceOrder() {
        val nowMs = LocalDate.of(2027, 1, 2)
            .atTime(18, 57)
            .atZone(TimetablePositionEstimator.IST)
            .toInstant()
            .toEpochMilli()

        // Deliberately shuffled and non-monotonic distances: time events must
        // still follow stop_sequence, so 18:57 is between TK and MYS.
        val estimate = TimetablePositionEstimator.estimate(
            stops = listOf(
                point("MYS", 19 * 60 + 10, 19 * 60 + 15, 75.0, 3),
                point("SBC", 18 * 60 + 15, 18 * 60 + 20, 0.0, 1),
                point("TK", 18 * 60 + 45, 18 * 60 + 47, 120.0, 2),
                point("BDVT", 19 * 60 + 40, 19 * 60 + 45, 160.0, 4)
            ),
            runDays = 127,
            nowMs = nowMs
        )

        assertNotNull(estimate)
        assertEquals("TK", estimate?.stationCode)
        assertEquals("MYS", estimate?.nextStationCode)
    }

    private fun point(
        stationCode: String,
        arrivalMin: Int,
        departureMin: Int,
        distanceKm: Double,
        stopSequence: Int
    ) = TimetableSchedulePoint(
        stationCode = stationCode,
        stationName = stationCode,
        arrivalMin = arrivalMin,
        departureMin = departureMin,
        distanceKm = distanceKm,
        stopSequence = stopSequence
    )
}
