package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffSpeedEstimatorTest {
    private val estimator = HandoffSpeedEstimator()

    @Test
    fun knownTowerDistanceAndElapsedTimeProduceExpectedSpeed() {
        val last = TowerLocation("LTE:1:10:100", 0.0, 0.0)
        val current = TowerLocation("LTE:1:10:101", 0.0, 1.0)

        val speedKmh = estimator.computeSpeed(last, current, elapsedMs = 3_600_000L)

        assertEquals(111.195, speedKmh!!, 0.01)
    }

    @Test
    fun zeroOrNegativeElapsedTimeReturnsNull() {
        val last = TowerLocation("LTE:1:10:100", 12.0, 77.0)
        val current = TowerLocation("LTE:1:10:101", 12.1, 77.0)

        assertNull(estimator.computeSpeed(last, current, elapsedMs = 0L))
        assertNull(estimator.computeSpeed(last, current, elapsedMs = -1L))
    }

    @Test
    fun invalidOrMissingTowerCoordinatesReturnNull() {
        val valid = TowerLocation("LTE:1:10:100", 12.0, 77.0)
        val missing = TowerLocation("LTE:1:10:101", null, 77.1)
        val invalid = TowerLocation("LTE:1:10:102", 95.0, 77.1)

        assertNull(estimator.computeSpeed(valid, missing, elapsedMs = 60_000L))
        assertNull(estimator.computeSpeed(valid, invalid, elapsedMs = 60_000L))
        assertNull(
            estimator.computeSpeed(
                TowerLocation("", 12.0, 77.0),
                valid,
                elapsedMs = 60_000L
            )
        )
    }

    @Test
    fun rollingMedianRejectsOneOutlierTransition() {
        val speeds = listOf(50.0, 52.0, 49.0, 51.0, 300.0)
        speeds.forEachIndexed { index, speed ->
            val deltaLongitude = longitudeDeltaForSpeed(speed, elapsedMs = 60_000L)
            val result = estimator.recordTransition(
                lastTower = TowerLocation("from-$index", 0.0, 0.0),
                currentTower = TowerLocation("to-$index", 0.0, deltaLongitude),
                elapsedMs = 60_000L
            )
            assertTrue(result != null)
        }

        assertEquals(5, estimator.recentTransitionCount)
        assertEquals(51.0, estimator.smoothedSpeedKmh!!, 0.15)
    }

    @Test
    fun sameTowerAndIdenticalCoordinatesProduceZeroSpeed() {
        val first = TowerLocation("LTE:1:10:100", 12.0, 77.0)
        val sameId = TowerLocation("LTE:1:10:100", 12.001, 77.001)
        val sameCoordinates = TowerLocation("LTE:1:10:101", 12.0, 77.0)

        assertEquals(0.0, estimator.computeSpeed(first, sameId, 60_000L)!!, 0.0)
        assertEquals(0.0, estimator.computeSpeed(first, sameCoordinates, 60_000L)!!, 0.0)
    }

    @Test
    fun smoothedSpeedIsClampedToMaximumRailSpeed() {
        val last = TowerLocation("LTE:1:10:100", 0.0, 0.0)
        val current = TowerLocation("LTE:1:10:101", 0.0, 1.0)

        val rawSpeed = estimator.computeSpeed(last, current, elapsedMs = 1_000L)
        val smoothed = estimator.recordTransition(last, current, elapsedMs = 1_000L)

        assertTrue(rawSpeed!! > HandoffSpeedEstimator.MAX_RAIL_SPEED_KMH)
        assertEquals(HandoffSpeedEstimator.MAX_RAIL_SPEED_KMH, smoothed!!, 0.0)
    }

    @Test
    fun ringBufferRemainsBoundedAndCanBeReset() {
        repeat(10) { index ->
            val deltaLongitude = longitudeDeltaForSpeed(40.0 + index, elapsedMs = 60_000L)
            estimator.recordTransition(
                TowerLocation("from-$index", 0.0, 0.0),
                TowerLocation("to-$index", 0.0, deltaLongitude),
                elapsedMs = 60_000L
            )
        }

        assertEquals(HandoffSpeedEstimator.DEFAULT_MAX_TRANSITIONS, estimator.recentTransitionCount)
        estimator.reset()
        assertEquals(0, estimator.recentTransitionCount)
        assertNull(estimator.smoothedSpeedKmh)
    }

    private fun longitudeDeltaForSpeed(speedKmh: Double, elapsedMs: Long): Double {
        val distanceKm = speedKmh * (elapsedMs / 3_600_000.0)
        return distanceKm / 111.1950802335
    }
}
