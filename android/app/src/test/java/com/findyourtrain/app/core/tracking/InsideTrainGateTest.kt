package com.findyourtrain.app.core.tracking

import com.findyourtrain.app.core.sync.TrainPingSanityPolicy
import com.findyourtrain.app.core.util.UserSettingsData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsideTrainGateTest {
    @Test
    fun toggleOffBlocksGpsCoordinatesForCellIdOnlyTracking() {
        assertNull(
            InsideTrainGate.coordinatesOrNull(
                latitude = 12.97,
                longitude = 77.57,
                insideTrainEnabled = false
            )
        )
    }

    @Test
    fun toggleOnPassesGpsFixToExistingCorridorAndSpeedChecks() {
        val coordinates = InsideTrainGate.coordinatesOrNull(
            latitude = 12.97,
            longitude = 77.57,
            insideTrainEnabled = true
        )
        assertNotNull(coordinates)
        val fix = coordinates!!
        val latitude = fix.latitude!!
        val longitude = fix.longitude!!
        val matcher = RailMapMatcher(
            listOf(
                RailSegment(1L, 12.97, 77.56, 12.97, 77.58)
            )
        )
        val snap = matcher.snapToNearestSegment(latitude, longitude)
        assertNotNull(snap)
        assertTrue(matcher.isInsideRailCorridor(latitude, longitude, 200.0))
        assertNull(
            TrainPingSanityPolicy.rejectionReason(
                impliedSpeedKmh = 160.0,
                latitude = latitude,
                longitude = longitude,
                corridorDistanceMeters = snap!!.distanceMeters
            )
        )
        assertEquals(0.0, snap.distanceMeters, 0.01)
        assertEquals(
            "speed_out_of_range",
            TrainPingSanityPolicy.rejectionReason(
                impliedSpeedKmh = 160.01,
                latitude = latitude,
                longitude = longitude,
                corridorDistanceMeters = snap.distanceMeters
            )
        )
    }

    @Test
    fun defaultStateIsOff() {
        assertFalse(UserSettingsData().insideTrainEnabled)
        assertFalse(InsideTrainGate.isGpsAllowed())
        assertNull(InsideTrainGate.coordinatesOrNull(latitude = 12.97, longitude = 77.57))
    }
}
