package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EtaCalculatorTest {

    @Test
    fun onTimeTrainAtNormalSpeedUsesReferenceTravelTime() {
        val predictions = EtaCalculator.calculate(
            currentDelayMinutes = 0,
            upcomingStations = listOf(
                UpcomingStationDistance("AAA", "Alpha", 31.0),
                UpcomingStationDistance("BBB", "Beta", 62.0)
            ),
            smoothedHandoffSpeedKmh = 62.0
        )

        assertEquals(2, predictions.size)
        assertEquals(30, predictions[0].etaMinutesFromNow)
        assertEquals(60, predictions[1].etaMinutesFromNow)
        assertEquals(0, predictions[0].projectedDelayMinutes)
        assertEquals(0, predictions[1].projectedDelayMinutes)
    }

    @Test
    fun delayedTrainPreservesDelayAtReferencePaceAndAdjustsWhenFaster() {
        val stations = listOf(
            UpcomingStationDistance("AAA", "Alpha", 31.0),
            UpcomingStationDistance("BBB", "Beta", 62.0)
        )

        val referencePace = EtaCalculator.calculate(
            currentDelayMinutes = 20,
            upcomingStations = stations,
            smoothedHandoffSpeedKmh = EtaCalculator.DEFAULT_SPEED_KMH
        )

        assertEquals(50, referencePace[0].etaMinutesFromNow)
        assertEquals(80, referencePace[1].etaMinutesFromNow)
        assertEquals(20, referencePace[0].projectedDelayMinutes)
        assertEquals(20, referencePace[1].projectedDelayMinutes)

        val fasterPace = EtaCalculator.calculate(
            currentDelayMinutes = 20,
            upcomingStations = stations,
            smoothedHandoffSpeedKmh = 124.0
        )

        assertEquals(5, fasterPace[0].projectedDelayMinutes)
        assertEquals(-10, fasterPace[1].projectedDelayMinutes)
        assertEquals(35, fasterPace[0].etaMinutesFromNow)
        assertEquals(50, fasterPace[1].etaMinutesFromNow)
    }

    @Test
    fun nullOrZeroHandoffSpeedUsesTheSameSafeFallback() {
        val stations = listOf(
            UpcomingStationDistance("AAA", "Alpha", 31.0),
            UpcomingStationDistance("BBB", "Beta", 62.0)
        )

        val nullSpeed = EtaCalculator.calculate(12, stations, null)
        val zeroSpeed = EtaCalculator.calculate(12, stations, 0.0)
        val fallbackSpeed = EtaCalculator.calculate(
            12,
            stations,
            EtaCalculator.DEFAULT_SPEED_KMH
        )

        assertEquals(fallbackSpeed, nullSpeed)
        assertEquals(fallbackSpeed, zeroSpeed)
    }

    @Test
    fun extremeSpeedDistanceAndDelayValuesAreClamped() {
        val extremeDelay = EtaCalculator.calculate(
            currentDelayMinutes = Int.MAX_VALUE,
            upcomingStations = listOf(
                UpcomingStationDistance("AAA", "Alpha", 31.0)
            ),
            smoothedHandoffSpeedKmh = EtaCalculator.DEFAULT_SPEED_KMH
        ).single()

        assertEquals(EtaCalculator.MAX_DELAY_MINUTES, extremeDelay.projectedDelayMinutes)
        assertEquals(390, extremeDelay.etaMinutesFromNow)

        val extremeSpeed = EtaCalculator.calculate(
            currentDelayMinutes = 20,
            upcomingStations = listOf(
                UpcomingStationDistance("BBB", "Beta", 31.0)
            ),
            smoothedHandoffSpeedKmh = Double.MAX_VALUE
        ).single()
        assertTrue(extremeSpeed.projectedDelayMinutes in
            EtaCalculator.MIN_DELAY_MINUTES..EtaCalculator.MAX_DELAY_MINUTES)
        assertTrue(extremeSpeed.etaMinutesFromNow in 0..EtaCalculator.MAX_ETA_MINUTES)

        val extremeDistanceAndSlowSpeed = EtaCalculator.calculate(
            currentDelayMinutes = Int.MAX_VALUE,
            upcomingStations = listOf(
                UpcomingStationDistance("CCC", "Gamma", Double.MAX_VALUE)
            ),
            smoothedHandoffSpeedKmh = 0.01
        ).single()
        assertEquals(EtaCalculator.MAX_DELAY_MINUTES, extremeDistanceAndSlowSpeed.projectedDelayMinutes)
        assertEquals(EtaCalculator.MAX_ETA_MINUTES, extremeDistanceAndSlowSpeed.etaMinutesFromNow)
    }

    @Test
    fun emptyUpcomingStationListReturnsNoPredictions() {
        assertTrue(
            EtaCalculator.calculate(
                currentDelayMinutes = 5,
                upcomingStations = emptyList(),
                smoothedHandoffSpeedKmh = 70.0
            ).isEmpty()
        )
    }
}
