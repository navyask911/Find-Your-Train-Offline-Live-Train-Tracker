package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Test

class DestinationAlarmUiStateTest {
    @Test
    fun primaryDestinationAlarmButtonSwitchesBetweenSetAndUpdateLabels() {
        assertEquals("Set Destination Alarm", destinationAlarmActionLabel(isArmed = false))
        assertEquals("Update Destination Alarm", destinationAlarmActionLabel(isArmed = true))
    }

    @Test
    fun armedAlarmUsesServiceStationRatherThanAStaleWhereSelection() {
        assertEquals(
            "UBL",
            resolveDestinationAlarmUiStationCode(
                isArmed = true,
                activeAlarmStationCode = "UBL",
                selectedStationCode = "DWR",
                finalStationCode = "SBC"
            )
        )
        assertEquals("Update Destination Alarm", destinationAlarmActionLabel(isArmed = true))
    }

    @Test
    fun disarmedAlarmUsesWhereSelectionAndFallsBackToFinalStop() {
        assertEquals(
            "DWR",
            resolveDestinationAlarmUiStationCode(
                isArmed = false,
                activeAlarmStationCode = "UBL",
                selectedStationCode = "DWR",
                finalStationCode = "SBC"
            )
        )
        assertEquals(
            "SBC",
            resolveDestinationAlarmUiStationCode(
                isArmed = false,
                activeAlarmStationCode = null,
                selectedStationCode = null,
                finalStationCode = "SBC"
            )
        )
        assertEquals("Set Destination Alarm", destinationAlarmActionLabel(isArmed = false))
    }
}
