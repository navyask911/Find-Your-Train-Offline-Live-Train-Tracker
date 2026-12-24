package com.findyourtrain.app.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrainPingSanityPolicyTest {
    @Test fun rejectsNegativeImpliedSpeed() {
        assertEquals("speed_out_of_range", reason(-0.01))
    }

    @Test fun rejectsSpeedAbove160Kmh() {
        assertEquals("speed_out_of_range", reason(160.01))
    }

    @Test fun acceptsInclusiveSpeedBoundaries() {
        assertNull(reason(0.0))
        assertNull(reason(160.0))
    }

    @Test fun rejectsOutsideCorridor() {
        assertEquals(
            "outside_route_corridor",
            TrainPingSanityPolicy.rejectionReason(80.0, 12.97, 77.57, 200.01)
        )
    }

    @Test fun rejectsCoordinateWithoutMeasuredCorridorOffset() {
        assertEquals(
            "outside_route_corridor",
            TrainPingSanityPolicy.rejectionReason(null, 12.97, 77.57, null)
        )
    }

    @Test fun acceptsAtCorridorBoundary() {
        assertNull(TrainPingSanityPolicy.rejectionReason(160.0, 12.97, 77.57, 200.0))
    }

    @Test fun keepsCellOnlyObservationWhenSpeedIsNotYetMeasurable() {
        assertNull(TrainPingSanityPolicy.rejectionReason(null, null, null, null))
    }

    @Test fun rejectsIncompleteCoordinatePair() {
        assertEquals(
            "invalid_coordinate_pair",
            TrainPingSanityPolicy.rejectionReason(null, 12.97, null, 1.0)
        )
    }

    private fun reason(speed: Double): String? =
        TrainPingSanityPolicy.rejectionReason(speed, null, null, null)
}
