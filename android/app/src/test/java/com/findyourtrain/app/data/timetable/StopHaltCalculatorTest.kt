package com.findyourtrain.app.data.timetable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StopHaltCalculatorTest {

    @Test
    fun calculatesStandardHaltDuration() {
        val result = StopHaltCalculator.calculate("10:00", "10:05")

        assertEquals(StopHaltType.HALT, result?.type)
        assertEquals(5, result?.durationMinutes)
    }

    @Test
    fun calculatesMidnightWraparoundDuration() {
        val result = StopHaltCalculator.calculate("23:55", "00:05")

        assertEquals(StopHaltType.HALT, result?.type)
        assertEquals(10, result?.durationMinutes)
    }

    @Test
    fun classifiesOriginAndTerminusStops() {
        val origin = StopHaltCalculator.calculate(
            arrivalTime = "05:55",
            departureTime = "06:00",
            isOrigin = true
        )
        val terminus = StopHaltCalculator.calculate(
            arrivalTime = "10:00",
            departureTime = "10:00",
            isTerminus = true
        )

        assertEquals(StopHaltType.ORIGIN, origin?.type)
        assertEquals(StopHaltType.TERMINUS, terminus?.type)
    }

    @Test
    fun identifiesPassThroughWhenArrivalAndDepartureAreEqual() {
        val result = StopHaltCalculator.calculate("12:30", "12:30")

        assertEquals(StopHaltType.PASS_THROUGH, result?.type)
        assertEquals(0, result?.durationMinutes)
    }

    @Test
    fun missingOrMalformedTimesReturnNullSafely() {
        assertNull(StopHaltCalculator.calculate(null, "10:05"))
        assertNull(StopHaltCalculator.calculate("10:00", null))
        assertNull(StopHaltCalculator.calculate("", "10:05"))
        assertNull(StopHaltCalculator.calculate("25:00", "10:05"))
        assertNull(StopHaltCalculator.calculate("10:00", "ten past ten"))
        assertNull(StopHaltCalculator.calculate("10:00 +99999d", "10:05 +99999d"))
    }

    @Test
    fun parsesTimetableDayOffsetAndAppliesPatchedScheduleTimes() {
        val result = StopHaltCalculator.calculate("23:55 +1d", "00:05 +2d")

        assertEquals(StopHaltType.HALT, result?.type)
        assertEquals(10, result?.durationMinutes)
    }
}
