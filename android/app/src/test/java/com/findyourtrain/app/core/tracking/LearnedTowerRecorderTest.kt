package com.findyourtrain.app.core.tracking

import com.findyourtrain.app.data.user.LearnedTowerEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedTowerRecorderTest {
    private val identity = LearnedTowerIdentity(12345L, 77, 10, 404)

    @Test
    fun insideTrainOffRejectsObservationWithoutWriting() = runBlocking {
        val harness = Harness()
        val result = harness.recorder.record(identity, null, false, nowMs = NOW)
        assertEquals(LearnedTowerRecordStatus.DISABLED, result.status)
        assertTrue(harness.rows.isEmpty())
    }

    @Test
    fun staleGpsStoresTowerWithNullCoordinates() = runBlocking {
        val harness = Harness()
        harness.recorder.record(
            identity,
            LearnedTowerGpsFix(12.0, 77.005, 12.0, NOW - LearnedTowerRecorder.GPS_FRESH_WINDOW_MS),
            true,
            nowMs = NOW
        )
        val stored = harness.rows.getValue(identity)
        assertNull(stored.latitude)
        assertNull(stored.longitude)
        assertNull(stored.accuracyMeters)
    }

    @Test
    fun inaccurateGpsStoresTowerWithNullCoordinates() = runBlocking {
        val harness = Harness()
        harness.recorder.record(
            identity,
            LearnedTowerGpsFix(12.0, 77.005, 100.01, NOW),
            true,
            nowMs = NOW
        )
        val stored = harness.rows.getValue(identity)
        assertNull(stored.latitude)
        assertNull(stored.longitude)
        assertNull(stored.accuracyMeters)
    }

    @Test
    fun alreadyBundledTowerIsNeverLearned() = runBlocking {
        val harness = Harness(bundledTower = true)
        val result = harness.recorder.record(identity, null, true, nowMs = NOW)
        assertEquals(LearnedTowerRecordStatus.BUNDLED_TOWER, result.status)
        assertTrue(harness.rows.isEmpty())
    }

    @Test
    fun gpsOutsideTwoHundredMetreRailCorridorIsRejected() = runBlocking {
        val harness = Harness()
        val result = harness.recorder.record(
            identity,
            LearnedTowerGpsFix(12.0025, 77.005, 15.0, NOW),
            true,
            nowMs = NOW
        )
        assertEquals(LearnedTowerRecordStatus.OUTSIDE_RAIL_CORRIDOR, result.status)
        assertTrue(harness.rows.isEmpty())
    }

    @Test
    fun duplicateSightingsDeduplicateAndIncrementSeenCount() = runBlocking {
        val harness = Harness()
        val first = harness.recorder.record(identity, null, true, nowMs = NOW)
        assertEquals(LearnedTowerRecordStatus.RECORDED, first.status)
        assertEquals(1, harness.rows.getValue(identity).seenCount)

        val second = harness.recorder.record(
            identity, null, true,
            nowMs = NOW + LearnedTowerRecorder.MIN_REPEAT_INTERVAL_MS
        )
        assertEquals(LearnedTowerRecordStatus.QUEUED, second.status)
        assertEquals(1, harness.rows.getValue(identity).seenCount)

        harness.recorder.flushPending(
            NOW + LearnedTowerRecorder.MIN_REPEAT_INTERVAL_MS + LearnedTowerRecorder.BATCH_INTERVAL_MS
        )
        val stored = harness.rows.getValue(identity)
        assertEquals(1, harness.rows.size)
        assertEquals(2, stored.seenCount)
        assertEquals(NOW, stored.firstSeenMs)
        assertEquals(NOW + LearnedTowerRecorder.MIN_REPEAT_INTERVAL_MS, stored.lastSeenMs)
    }

    @Test
    fun repeatedSightingsInOneBatchAreAllCounted() = runBlocking {
        val harness = Harness()
        harness.recorder.record(identity, null, true, nowMs = NOW)
        harness.recorder.record(
            identity, null, true,
            nowMs = NOW + LearnedTowerRecorder.MIN_REPEAT_INTERVAL_MS
        )
        harness.recorder.record(
            identity, null, true,
            nowMs = NOW + 2 * LearnedTowerRecorder.MIN_REPEAT_INTERVAL_MS
        )
        harness.recorder.flushPending(
            NOW + 2 * LearnedTowerRecorder.MIN_REPEAT_INTERVAL_MS + LearnedTowerRecorder.BATCH_INTERVAL_MS
        )
        assertEquals(3, harness.rows.getValue(identity).seenCount)
        assertEquals(1, harness.rows.size)
    }

    @Test
    fun unchangedTowerIsThrottledForTenSeconds() = runBlocking {
        val harness = Harness()
        harness.recorder.record(identity, null, true, nowMs = NOW)
        val result = harness.recorder.record(
            identity, null, true,
            nowMs = NOW + LearnedTowerRecorder.MIN_REPEAT_INTERVAL_MS - 1L
        )
        assertEquals(LearnedTowerRecordStatus.BATTERY_THROTTLED, result.status)
        assertEquals(1, harness.rows.getValue(identity).seenCount)
    }

    private class Harness(bundledTower: Boolean = false) {
        val rows = linkedMapOf<LearnedTowerIdentity, LearnedTowerEntity>()
        private val railMatcher = RailMapMatcher(
            listOf(RailSegment(1L, 12.0, 77.0, 12.0, 77.01))
        )
        val recorder = LearnedTowerRecorder(
            bundledTowerExists = { bundledTower },
            upsertLearnedTower = { incoming ->
                val key = LearnedTowerIdentity(
                    incoming.cellId, incoming.lac, incoming.mnc, incoming.mcc
                )
                val previous = rows[key]
                rows[key] = if (previous == null) incoming else incoming.copy(
                    id = previous.id,
                    firstSeenMs = previous.firstSeenMs,
                    lastSeenMs = maxOf(previous.lastSeenMs, incoming.lastSeenMs),
                    seenCount = previous.seenCount + incoming.seenCount
                )
            },
            matcherFor = { _, _ -> railMatcher }
        )
    }

    companion object {
        private const val NOW = 1_700_000_000_000L
    }
}
