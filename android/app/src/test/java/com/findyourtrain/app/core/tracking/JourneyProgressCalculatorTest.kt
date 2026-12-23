package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JourneyProgressCalculatorTest {

    @Test
    fun calculatesMidRoutePercentageAndStopCounts() {
        val stops = routeStops(0.0, 100.0, 200.0, 300.0, 400.0)

        val summary = JourneyProgressCalculator.calculate(
            stops = stops,
            currentStopIndex = 2,
            currentDistanceKm = 250.0
        )

        assertEquals(2, summary.completedStops)
        assertEquals(3, summary.remainingStops)
        assertEquals(5, summary.totalStops)
        assertEquals(400.0, summary.totalRouteDistanceKm!!, 0.001)
        assertEquals(63, summary.progressPercent)
        assertEquals(1, summary.dayNumber)
    }

    @Test
    fun resolvesExplicitMultiDayOffsetsAcrossDayOneTwoAndThree() {
        val stops = listOf(
            stop(arrivalMin = 8 * 60, departureMin = 8 * 60 + 5, distanceKm = 0.0),
            stop(arrivalMin = 1500, departureMin = 1510, distanceKm = 100.0),
            stop(arrivalMin = 2940, departureMin = 2950, distanceKm = 200.0)
        )

        assertEquals(listOf(1, 2, 3), JourneyProgressCalculator.resolveDayNumbers(stops))
        assertEquals(1, JourneyProgressCalculator.calculate(stops, 0, 0.0).dayNumber)
        assertEquals(2, JourneyProgressCalculator.calculate(stops, 1, 100.0).dayNumber)
        assertEquals(3, JourneyProgressCalculator.calculate(stops, 2, 200.0).dayNumber)
        assertEquals(2940, JourneyProgressCalculator.parseScheduledMinute("01:00 +2d"))
    }

    @Test
    fun derivesDayOffsetsFromMidnightCrossingsWhenNoExplicitMarkerExists() {
        val stops = listOf(
            stop(arrivalMin = 23 * 60 + 50, departureMin = 23 * 60 + 55),
            stop(arrivalMin = 10, departureMin = 20),
            stop(arrivalMin = 30, departureMin = 35),
            stop(arrivalMin = 5, departureMin = 10)
        )

        assertEquals(listOf(1, 2, 2, 3), JourneyProgressCalculator.resolveDayNumbers(stops))
    }

    @Test
    fun originAndTerminusAreClampedToZeroAndOneHundredPercent() {
        val stops = routeStops(0.0, 50.0, 100.0)

        val origin = JourneyProgressCalculator.calculate(stops, 0, 0.0)
        val terminus = JourneyProgressCalculator.calculate(stops, 2, 100.0)

        assertEquals(0, origin.progressPercent)
        assertEquals(0, origin.completedStops)
        assertEquals(3, origin.remainingStops)
        assertEquals(100, terminus.progressPercent)
        assertEquals(3, terminus.completedStops)
        assertEquals(0, terminus.remainingStops)
    }

    @Test
    fun handlesEmptyRoutesMissingDistancesAndOutOfBoundsIndicesSafely() {
        val empty = JourneyProgressCalculator.calculate(
            stops = emptyList(),
            currentStopIndex = Int.MAX_VALUE,
            currentDistanceKm = Double.NaN
        )
        assertEquals(0, empty.progressPercent)
        assertEquals(0, empty.completedStops)
        assertEquals(0, empty.remainingStops)
        assertEquals(1, empty.dayNumber)
        assertNull(empty.totalRouteDistanceKm)

        val withoutDistances = listOf(
            stop(arrivalMin = 100, departureMin = 105),
            stop(arrivalMin = 200, departureMin = 205),
            stop(arrivalMin = 300, departureMin = 305)
        )
        val fallback = JourneyProgressCalculator.calculate(
            stops = withoutDistances,
            currentStopIndex = 1,
            currentDistanceKm = Double.NaN
        )
        assertNull(fallback.totalRouteDistanceKm)
        assertEquals(50, fallback.progressPercent)
        assertEquals(1, fallback.completedStops)
        assertEquals(2, fallback.remainingStops)

        val beforeOrigin = JourneyProgressCalculator.calculate(withoutDistances, -50)
        val afterTerminus = JourneyProgressCalculator.calculate(withoutDistances, 50)
        assertEquals(0, beforeOrigin.progressPercent)
        assertEquals(100, afterTerminus.progressPercent)
        assertEquals(3, afterTerminus.completedStops)
    }

    @Test
    fun handlesSingleStopRoutesAndInvalidScheduledTimeMarkers() {
        val single = JourneyProgressCalculator.calculate(
            stops = listOf(stop(arrivalMin = 90, departureMin = 95, distanceKm = 0.0)),
            currentStopIndex = 0,
            currentDistanceKm = 0.0
        )

        assertEquals(0, single.progressPercent)
        assertEquals(0, single.completedStops)
        assertEquals(1, single.remainingStops)
        assertNull(single.totalRouteDistanceKm)
        assertEquals(1, single.dayNumber)

        assertNull(JourneyProgressCalculator.parseScheduledMinute(null))
        assertNull(JourneyProgressCalculator.parseScheduledMinute("25:00"))
        assertNull(JourneyProgressCalculator.parseScheduledMinute("00:61 +1d"))
        assertNull(JourneyProgressCalculator.parseScheduledMinute("not a time"))
    }

    private fun routeStops(vararg distances: Double) = distances.mapIndexed { index, distance ->
        stop(
            arrivalMin = 8 * 60 + index * 60,
            departureMin = 8 * 60 + index * 60 + 5,
            distanceKm = distance
        )
    }

    private fun stop(
        arrivalMin: Int? = null,
        departureMin: Int? = null,
        distanceKm: Double? = null
    ) = JourneyProgressStop(
        arrivalMin = arrivalMin,
        departureMin = departureMin,
        distanceKm = distanceKm
    )
}
