package com.findyourtrain.app

import com.findyourtrain.app.core.sync.PingAdmissionPolicy
import com.findyourtrain.app.core.sync.PingAdmissionState
import com.findyourtrain.app.core.sync.PingObservation
import com.findyourtrain.app.core.sync.PingSyncMode
import com.findyourtrain.app.core.sync.TrainPingBatchCodec
import com.findyourtrain.app.core.sync.policy
import com.findyourtrain.app.data.pings.TrainPingOutboxEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PingSyncArchitectureTest {
    @Test
    fun sameCellIsDeduplicatedAndOnlySeenMetadataAdvances() {
        val now = 1_800_000_000_000L
        val prior = PingAdmissionState(
            lastCid = 123,
            lastLac = 456,
            lastMnc = 404,
            seenCount = 2,
            lastSeenEpoch = now / 1000L - 10,
            lastEnqueuedAtMs = now - 60_000L,
            lastLatitudeE4 = 123000,
            lastLongitudeE4 = 770000
        )

        val result = PingAdmissionPolicy.evaluate(
            prior,
            PingObservation(123, 456, 404, now),
            PingSyncMode.BALANCED
        )

        assertFalse(result.enqueue)
        assertEquals("duplicate_cell_below_movement_gate", result.reason)
        assertEquals(3, result.state.seenCount)
        assertEquals(now / 1000L, result.state.lastSeenEpoch)
        assertEquals(prior.lastEnqueuedAtMs, result.state.lastEnqueuedAtMs)
    }

    @Test
    fun newCellCanBeQueuedAfterMinimumIntervalWithoutGps() {
        val now = 1_800_000_000_000L
        val prior = PingAdmissionState(
            lastCid = 100,
            lastLac = 200,
            lastMnc = 404,
            seenCount = 8,
            lastEnqueuedAtMs = now - PingSyncMode.BALANCED.policy().minimumIntervalMs
        )

        val result = PingAdmissionPolicy.evaluate(
            prior,
            PingObservation(101, 200, 404, now),
            PingSyncMode.BALANCED
        )

        assertTrue(result.enqueue)
        assertEquals(101, result.state.lastCid ?: -1)
        assertEquals(1, result.state.seenCount)
        assertNull(result.latitudeE4)
        assertNull(result.longitudeE4)
    }

    @Test
    fun rateLimitedNewCellDoesNotReplaceLastRecordedCell() {
        val now = 1_800_000_000_000L
        val prior = PingAdmissionState(
            lastCid = 100,
            lastLac = 200,
            lastMnc = 404,
            seenCount = 4,
            lastEnqueuedAtMs = now - 30_000L
        )

        val result = PingAdmissionPolicy.evaluate(
            prior,
            PingObservation(101, 200, 404, now),
            PingSyncMode.BALANCED
        )

        assertFalse(result.enqueue)
        assertEquals("minimum_interval", result.reason)
        assertEquals(100, result.state.lastCid ?: -1)
        assertEquals(4, result.state.seenCount)
    }

    @Test
    fun firstLowConfidenceGpsFixBypassesCellOnlyMinimumInterval() {
        val firstCellPingAt = 1_800_000_000_000L
        val cellOnly = PingAdmissionPolicy.evaluate(
            PingAdmissionState(),
            PingObservation(
                cid = 123,
                lac = 456,
                mnc = 404,
                observedAtMs = firstCellPingAt,
                verifiedSampleCount = 1
            ),
            PingSyncMode.BALANCED
        )
        assertTrue(cellOnly.enqueue)
        assertNull(cellOnly.state.lastLatitudeE4)
        assertNull(cellOnly.state.lastLongitudeE4)

        val gpsFixAt = firstCellPingAt + 10_000L
        val firstGpsFix = PingAdmissionPolicy.evaluate(
            cellOnly.state,
            PingObservation(
                cid = 123,
                lac = 456,
                mnc = 404,
                observedAtMs = gpsFixAt,
                latitude = 12.9040,
                longitude = 77.6040,
                verifiedSampleCount = 1
            ),
            PingSyncMode.BALANCED
        )

        assertTrue("First low-confidence GPS fix must bypass the cell-only interval.", firstGpsFix.enqueue)
        assertEquals("admitted", firstGpsFix.reason)
        assertEquals(129040, firstGpsFix.latitudeE4)
        assertEquals(776040, firstGpsFix.longitudeE4)
        assertEquals(gpsFixAt, firstGpsFix.state.lastEnqueuedAtMs)
        assertEquals(2, firstGpsFix.state.hourCount)
    }

    @Test
    fun matureTowerDriftFixBypassesTheOrdinaryPingInterval() {
        val now = 1_800_000_000_000L
        val prior = PingAdmissionState(
            lastCid = 123,
            lastLac = 456,
            lastMnc = 404,
            seenCount = 4,
            lastEnqueuedAtMs = now - 30_000L,
            lastLatitudeE4 = 129000,
            lastLongitudeE4 = 776000
        )

        val drift = PingAdmissionPolicy.evaluate(
            prior,
            PingObservation(
                cid = 123,
                lac = 456,
                mnc = 404,
                observedAtMs = now,
                latitude = 12.9200,
                longitude = 77.6000,
                verifiedSampleCount = 20,
                driftVerification = true
            ),
            PingSyncMode.BALANCED
        )

        assertTrue("Verified drift must not wait for the normal ping interval.", drift.enqueue)
        assertEquals(129200, drift.latitudeE4)
        assertEquals(776000, drift.longitudeE4)
        assertEquals(now, drift.state.lastEnqueuedAtMs)
    }

    @Test
    fun matureTowerReceivesBoundedPeriodicGpsVerification() {
        val now = 1_800_000_000_000L
        val balancedInterval = PingSyncMode.BALANCED.policy().matureTowerGpsVerificationIntervalMs
        val conservativeInterval = PingSyncMode.CONSERVATIVE.policy().matureTowerGpsVerificationIntervalMs

        assertEquals(15 * 60_000L, balancedInterval)
        assertEquals(30 * 60_000L, conservativeInterval)
        assertTrue(
            PingAdmissionPolicy.shouldVerifyMatureTower(
                sampleCount = 5,
                lastGpsSampleAtMs = now - balancedInterval,
                nowMs = now,
                mode = PingSyncMode.BALANCED
            )
        )
        assertFalse(
            PingAdmissionPolicy.shouldVerifyMatureTower(
                sampleCount = 5,
                lastGpsSampleAtMs = now - balancedInterval + 1L,
                nowMs = now,
                mode = PingSyncMode.BALANCED
            )
        )
        assertFalse(
            PingAdmissionPolicy.shouldVerifyMatureTower(
                sampleCount = 4,
                lastGpsSampleAtMs = now - balancedInterval * 2,
                nowMs = now,
                mode = PingSyncMode.BALANCED
            )
        )
        assertTrue(
            PingAdmissionPolicy.shouldVerifyMatureTower(
                sampleCount = 5,
                lastGpsSampleAtMs = 0L,
                nowMs = now,
                mode = PingSyncMode.BALANCED
            )
        )
    }

    @Test
    fun movementGateRequiresThresholdAndQuantizesToFourDecimals() {
        val now = 1_800_000_000_000L
        val prior = PingAdmissionState(
            lastCid = 123,
            lastLac = 456,
            lastMnc = 404,
            lastEnqueuedAtMs = now - 10 * 60_000L,
            lastLatitudeE4 = 120000,
            lastLongitudeE4 = 770000
        )
        val below = PingAdmissionPolicy.evaluate(
            prior,
            PingObservation(123, 456, 404, now, latitude = 12.001, longitude = 77.0),
            PingSyncMode.BALANCED
        )
        assertFalse(below.enqueue)

        val above = PingAdmissionPolicy.evaluate(
            prior,
            PingObservation(123, 456, 404, now, latitude = 12.004, longitude = 77.0),
            PingSyncMode.BALANCED
        )
        assertTrue(above.enqueue)
        assertEquals(120040, above.latitudeE4)
        assertEquals(770000, above.longitudeE4)
    }

    @Test
    fun missingMncIsRejectedAndOffModeDoesNotAdmitUploads() {
        val now = 1_800_000_000_000L
        val missingMnc = PingAdmissionPolicy.evaluate(
            PingAdmissionState(),
            PingObservation(1, 2, null, now),
            PingSyncMode.BALANCED
        )
        assertFalse(missingMnc.enqueue)
        assertEquals("missing_or_invalid_mnc", missingMnc.reason)

        val off = PingAdmissionPolicy.evaluate(
            PingAdmissionState(),
            PingObservation(1, 2, 404, now),
            PingSyncMode.OFF
        )
        assertFalse(off.enqueue)
        assertEquals("sync_disabled", off.reason)
    }

    @Test
    fun gpsSamplingFollowsCacheConfidenceEvenWhenCloudSyncIsOff() {
        assertTrue(PingAdmissionPolicy.shouldSampleGps(null, PingSyncMode.BALANCED))
        assertTrue(PingAdmissionPolicy.shouldSampleGps(4, PingSyncMode.BALANCED))
        assertFalse(PingAdmissionPolicy.shouldSampleGps(8, PingSyncMode.BALANCED))
        assertTrue(PingAdmissionPolicy.shouldSampleGps(4, PingSyncMode.OFF))
    }

    @Test
    fun coordinateDistanceUsesMetersAndDetectsDrift() {
        val distance = PingAdmissionPolicy.distanceMeters(12.0, 77.0, 12.01, 77.0)
        assertTrue(distance in 1_000.0..1_150.0)
    }

    @Test
    fun compactBatchGzipRoundTripRestoresAbsoluteAndDeltaCoordinates() {
        val rows = listOf(
            TrainPingOutboxEntity(
                id = 1, clientPingId = "f2976ca4-1b2f-4b54-9c4a-000000000001",
                trainNo = "12609", cid = 11, lac = 22, mnc = 404, observedAtMs = 1000,
                latitudeE4 = 123456, longitudeE4 = 765432
            ),
            TrainPingOutboxEntity(
                id = 2, clientPingId = "f2976ca4-1b2f-4b54-9c4a-000000000002",
                trainNo = "12609", cid = 12, lac = 22, mnc = 404, observedAtMs = 2000,
                latitudeE4 = 123500, longitudeE4 = 765500
            ),
            TrainPingOutboxEntity(
                id = 3, clientPingId = "f2976ca4-1b2f-4b54-9c4a-000000000003",
                trainNo = "12609", cid = 13, lac = 22, mnc = 404, observedAtMs = 3000
            ),
            TrainPingOutboxEntity(
                id = 4, clientPingId = "f2976ca4-1b2f-4b54-9c4a-000000000004",
                trainNo = "12609", cid = 14, lac = 22, mnc = 404, observedAtMs = 4000,
                latitudeE4 = 123600, longitudeE4 = 765600
            )
        )

        val encoded = TrainPingBatchCodec.encode(rows)
        assertTrue(encoded.gzipBody.isNotEmpty())
        val decoded = TrainPingBatchCodec.decodeGzip(encoded.gzipBody)

        assertEquals(4, decoded.size)
        assertEquals(123456, decoded[0].latitudeE4)
        assertEquals(765432, decoded[0].longitudeE4)
        assertEquals(123500, decoded[1].latitudeE4)
        assertEquals(765500, decoded[1].longitudeE4)
        assertNull(decoded[2].latitudeE4)
        assertNull(decoded[2].longitudeE4)
        assertEquals(123600, decoded[3].latitudeE4)
        assertEquals(765600, decoded[3].longitudeE4)
    }

    @Test
    fun compactBatchSchemaGroupsMetadataAndCarriesMnc() {
        val batch = TrainPingBatchCodec.encode(
            listOf(
                TrainPingOutboxEntity(
                    id = 5,
                    clientPingId = "f2976ca4-1b2f-4b54-9c4a-000000000005",
                    trainNo = "12001",
                    cid = 99,
                    lac = 88,
                    mnc = 405,
                    observedAtMs = 1_700_000_000_000L
                )
            )
        )
        val root = JSONObject(batch.json)
        assertEquals(1, root.getInt("v"))
        assertNotNull(root.getString("b"))
        val group = root.getJSONArray("g").getJSONObject(0)
        assertEquals("12001", group.getString("n"))
        assertEquals(405, group.getInt("m"))
        assertEquals(88, group.getInt("l"))
        assertEquals(99, group.getJSONArray("c").getInt(0))
        assertEquals(1, group.getJSONArray("t").length())
        assertEquals(1, group.getJSONArray("p").length())
        assertFalse(batch.json.contains("pnr"))
        assertFalse(batch.json.contains("recent_searches"))
    }
}
