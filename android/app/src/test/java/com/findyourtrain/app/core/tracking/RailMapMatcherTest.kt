package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RailMapMatcherTest {
    private val railway = listOf(
        RailSegment(
            id = 101L,
            startLatitude = 12.0,
            startLongitude = 77.0,
            endLatitude = 12.0,
            endLongitude = 77.01
        )
    )

    @Test
    fun snapToNearestSegmentProjectsFixOntoNearestRailEdge() {
        val matcher = RailMapMatcher(railway)

        val result = matcher.snapToNearestSegment(lat = 12.0005, lon = 77.005)

        assertNotNull(result)
        result!!
        assertEquals(101L, result.segmentId)
        assertEquals(12.0, result.latitude, 1e-6)
        assertEquals(77.005, result.longitude, 1e-6)
        assertTrue(result.distanceMeters in 54.0..57.0)
    }

    @Test
    fun isInsideRailCorridorHonoursTwoHundredMetreThreshold() {
        val matcher = RailMapMatcher(railway)

        // About 100 m north of the line.
        assertTrue(matcher.isInsideRailCorridor(lat = 12.0009, lon = 77.005))
        // About 278 m north of the line.
        assertFalse(matcher.isInsideRailCorridor(lat = 12.0025, lon = 77.005))
        assertFalse(
            matcher.isInsideRailCorridor(
                lat = 12.0009,
                lon = 77.005,
                maxDistanceMeters = 50.0
            )
        )
    }

    @Test
    fun emptyGeometryIsUnavailableAndNeverClaimsCorridorMembership() {
        val matcher = RailMapMatcher(emptyList())

        assertFalse(matcher.hasGeometry)
        assertNull(matcher.snapToNearestSegment(lat = 12.0, lon = 77.0))
        assertFalse(matcher.isInsideRailCorridor(lat = 12.0, lon = 77.0))
    }

    @Test
    fun singlePointSegmentIsHandledAsADegenerateEdge() {
        val matcher = RailMapMatcher(
            listOf(
                RailSegment(
                    id = 202L,
                    startLatitude = 12.5,
                    startLongitude = 77.5,
                    endLatitude = 12.5,
                    endLongitude = 77.5
                )
            )
        )

        val result = matcher.snapToNearestSegment(lat = 12.5, lon = 77.5)

        assertNotNull(result)
        result!!
        assertEquals(202L, result.segmentId)
        assertEquals(12.5, result.latitude, 0.0)
        assertEquals(77.5, result.longitude, 0.0)
        assertEquals(0.0, result.distanceMeters, 0.001)
        assertTrue(matcher.isInsideRailCorridor(lat = 12.5, lon = 77.5))
    }

    @Test
    fun coordinatesOutsideIndiaBoundsAreRejected() {
        val matcher = RailMapMatcher(railway)

        assertNull(matcher.snapToNearestSegment(lat = 40.0, lon = 77.0))
        assertFalse(matcher.isInsideRailCorridor(lat = 40.0, lon = 77.0))
        assertNull(matcher.snapToNearestSegment(lat = 12.0, lon = 100.0))
    }

    @Test
    fun invalidSegmentsAreIgnored() {
        val matcher = RailMapMatcher(
            listOf(
                RailSegment(
                    id = 1L,
                    startLatitude = Double.NaN,
                    startLongitude = 77.0,
                    endLatitude = 12.0,
                    endLongitude = 77.01
                ),
                RailSegment(
                    id = 2L,
                    startLatitude = 40.0,
                    startLongitude = 77.0,
                    endLatitude = 40.1,
                    endLongitude = 77.1
                )
            )
        )

        assertFalse(matcher.hasGeometry)
        assertNull(matcher.snapToNearestSegment(lat = 12.0, lon = 77.0))
    }
}
