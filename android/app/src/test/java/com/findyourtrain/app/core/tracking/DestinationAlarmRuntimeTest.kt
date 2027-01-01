package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationAlarmRuntimeTest {
    @Test
    fun stopAlarmActionStopsRingingAndCleansResourcesOnce() {
        var cleanupCalls = 0
        val ringing = DestinationAlarmRingingState { cleanupCalls++ }
        val stopAction = "com.findyourtrain.app.ACTION_STOP_ALARM"
        val actionHandler = DestinationAlarmStopActionHandler { ringing.stop() }

        assertFalse(actionHandler.handle("some.other.action", stopAction))
        assertTrue(ringing.start())
        assertTrue(ringing.isRinging)
        assertTrue(actionHandler.handle(stopAction, stopAction))
        assertFalse(ringing.isRinging)
        assertEquals(1, cleanupCalls)

        // A repeated STOP_ALARM action is safe and does not clean twice.
        assertTrue(actionHandler.handle(stopAction, stopAction))
        assertEquals(1, cleanupCalls)
    }

    @Test
    fun firedAlarmPersistsAcrossServiceRecreationAndNewArmResetsIt() {
        val storage = InMemoryFireStorage()
        val config = DestinationAlarmConfig(
            trainNo = 63581,
            stationCode = "RPH",
            stationName = "Rampur Hat",
            targetDistanceKm = 112.0,
            mode = AlarmMode.DISTANCE_KM,
            threshold = 15
        )

        DestinationAlarmFireState(storage).markFired(config)
        assertTrue(DestinationAlarmFireState(storage).wasFired(config))

        // Constructing a new state adapter models a fresh service process.
        val restored = DestinationAlarmFireState(storage)
        assertTrue(restored.wasFired(config))

        restored.resetForNewArm(config)
        assertFalse(DestinationAlarmFireState(storage).wasFired(config))
    }

    @Test
    fun firedMarkerIsScopedToTrainAndDestinationStation() {
        val storage = InMemoryFireStorage()
        val state = DestinationAlarmFireState(storage)
        val first = DestinationAlarmConfig(63581, "RPH", "Rampur Hat", 112.0, AlarmMode.DISTANCE_KM, 15)
        val anotherStation = first.copy(stationCode = "SNT", stationName = "Sainthia", targetDistanceKm = 84.0)

        state.markFired(first)

        assertTrue(state.wasFired(first))
        assertFalse(state.wasFired(anotherStation))
    }

    @Test
    fun selectedStationWinsForBothSwitchAndButtonArmingResolver() {
        data class StationChoice(val code: String)
        val selected = StationChoice("SNT")
        val finalStop = StationChoice("RPH")

        // Both the switch and Set Destination Alarm button call this shared resolver.
        assertEquals(selected, selectDestinationAlarmStation(selected, finalStop))
        assertEquals(finalStop, selectDestinationAlarmStation(null, finalStop))
    }

    private class InMemoryFireStorage : DestinationAlarmFireStorage {
        private val fired = mutableSetOf<DestinationAlarmFireKey>()

        override fun isAlarmFired(key: DestinationAlarmFireKey): Boolean = key in fired
        override fun markAlarmFired(key: DestinationAlarmFireKey) { fired += key }
        override fun clearAlarmFired(key: DestinationAlarmFireKey) { fired -= key }
    }
}
