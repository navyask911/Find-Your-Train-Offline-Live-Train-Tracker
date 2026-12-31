package com.findyourtrain.app.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MissingTrainQueueStoreTest {
    @Test
    fun queuesUnknownNumberImmediatelyAsPendingUserEntry() {
        val queued = MissingTrainQueueStore.createEntry(
            trainNo = 66540,
            originStationCode = " ap ",
            recordedAtMs = 1_800_000_000_000L
        )
        assertEquals(66540, queued.trainNo)
        assertEquals("AP", queued.originStationCode)
        assertNull(queued.nearbyStationCode)
        assertEquals("USER_ENTRY", queued.source)
        assertEquals("PENDING_ENRICHMENT", queued.status)
        assertEquals(1_800_000_000_000L, queued.recordedAtMs)
    }

    @Test
    fun queuesUnknownNumberWithoutStationWhenLocationIsUnavailable() {
        val queued = MissingTrainQueueStore.createEntry(56231, 1_800_000_000_000L)
        assertNull(queued.originStationCode)
        assertEquals("PENDING_ENRICHMENT", queued.status)
    }

    @Test
    fun rejectsInvalidTrainNumberAndStationCode() {
        assertThrows(IllegalArgumentException::class.java) {
            MissingTrainQueueStore.createEntry(0, 1_800_000_000_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MissingTrainQueueStore.createEntry(66540, 1_800_000_000_000L, "bad code")
        }
    }
}
