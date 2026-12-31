package com.findyourtrain.app.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TrainObservationStoreTest {
    @Test
    fun normalizesStationAndStoresExactSourceAndRunMask() {
        val observation = TrainObservationStore.create(
            trainNo = 16215,
            stationCode = " sbc ",
            stopSequence = 17,
            observedArrivalMs = 1_800_000_000_000L,
            observedDepartureMs = null,
            source = TrainObservationSource.GPS_MATCH,
            confidenceScore = 0.82,
            recordedAtMs = 1_800_000_001_000L,
            daysOfRun = 0b0010101
        )

        assertEquals("SBC", observation.stationCode)
        assertEquals("GPS_MATCH", observation.source)
        assertEquals(0b0010101, observation.daysOfRun)
        assertEquals(17, observation.stopSequence)
    }

    @Test
    fun rejectsInvalidConfidenceAndInvalidDayMask() {
        assertThrows(IllegalArgumentException::class.java) {
            TrainObservationStore.create(
                trainNo = 1,
                stationCode = "SBC",
                stopSequence = 1,
                observedArrivalMs = 1L,
                observedDepartureMs = null,
                source = TrainObservationSource.USER_ENTRY,
                confidenceScore = 1.2,
                recordedAtMs = 2L,
                daysOfRun = 127
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            TrainObservationStore.create(
                trainNo = 1,
                stationCode = "SBC",
                stopSequence = 1,
                observedArrivalMs = 1L,
                observedDepartureMs = null,
                source = TrainObservationSource.CELL_ID,
                confidenceScore = 0.5,
                recordedAtMs = 2L,
                daysOfRun = 128
            )
        }
    }

    @Test
    fun rejectsRowsWithoutAStopOrObservedTime() {
        assertThrows(IllegalArgumentException::class.java) {
            TrainObservationStore.create(
                trainNo = 1,
                stationCode = "SBC",
                stopSequence = 0,
                observedArrivalMs = null,
                observedDepartureMs = null,
                source = TrainObservationSource.CELL_ID,
                confidenceScore = 0.5,
                recordedAtMs = 2L,
                daysOfRun = 127
            )
        }
    }
}
