package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingControlsPresentationTest {
    @Test
    fun stopImmediatelyReturnsStartButtonToReadyTone() {
        val active = trackingStartButtonPresentation(isTracking = true)
        assertTrue(active.isTracking)
        assertEquals("Update Alarm", active.label)
        assertEquals(TrackingStartButtonTone.ACTIVE, active.tone)

        val stopped = trackingStartButtonPresentation(isTracking = false)
        assertFalse(stopped.isTracking)
        assertEquals("Start Live", stopped.label)
        assertEquals(TrackingStartButtonTone.READY, stopped.tone)
    }
}
