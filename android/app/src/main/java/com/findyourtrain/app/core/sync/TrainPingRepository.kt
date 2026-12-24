package com.findyourtrain.app.core.sync

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.findyourtrain.app.core.tracking.InsideTrainGate
import com.findyourtrain.app.core.util.UserSettingsStore
import com.findyourtrain.app.core.work.PingSyncScheduler
import com.findyourtrain.app.data.pings.TrainPingDatabase
import com.findyourtrain.app.data.pings.TrainPingObservationStateEntity
import com.findyourtrain.app.data.pings.TrainPingOutboxEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local admission and durable outbox boundary. Only explicitly consented
 * cell metadata/GPS observations enter this database; personal journey data
 * is not available to this repository.
 */
class TrainPingRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = TrainPingDatabase.getInstance(appContext)
    private val dao = database.dao()
    private val mutex = Mutex()

    suspend fun beginTrip(trainNo: Int) = mutex.withLock {
        if (trainNo !in 1..99_999) return@withLock
        val key = trainNo.toString()
        val prior = dao.getObservationState(key) ?: TrainPingObservationStateEntity(trainNo = key)
        dao.saveObservationState(
            prior.copy(
                lastCid = null,
                lastLac = null,
                lastMnc = null,
                seenCount = 0,
                lastLatitudeE4 = null,
                lastLongitudeE4 = null,
                tripCount = 0
            )
        )
    }

    suspend fun recordObservation(
        trainNo: Int,
        cid: Int,
        lac: Int,
        mnc: Int?,
        observedAtMs: Long,
        latitude: Double?,
        longitude: Double?,
        verifiedSampleCount: Int?,
        driftVerification: Boolean,
        impliedSpeedKmh: Double? = null,
        corridorDistanceMeters: Double? = null
    ): Boolean = mutex.withLock {
        if (trainNo !in 1..99_999) return@withLock false
        val mode = PingSyncMode.fromKey(UserSettingsStore(appContext).load().pingSyncMode)
        if (mode == PingSyncMode.OFF) return@withLock false

        val gpsCoordinates = InsideTrainGate.coordinatesOrNull(
            latitude = latitude,
            longitude = longitude,
            insideTrainEnabled = UserSettingsStore(appContext).load().insideTrainEnabled
        )
        val uploadLatitude = gpsCoordinates?.latitude
        val uploadLongitude = gpsCoordinates?.longitude
        val uploadCorridorDistance = if (gpsCoordinates != null) corridorDistanceMeters else null

        val rejection = TrainPingSanityPolicy.rejectionReason(
            impliedSpeedKmh = impliedSpeedKmh,
            latitude = uploadLatitude,
            longitude = uploadLongitude,
            corridorDistanceMeters = uploadCorridorDistance
        )
        if (rejection != null) {
            // Reject locally before updating admission state or inserting an outbox row.
            Log.w(TAG, "Rejected train ping locally ($rejection); it was not enqueued.")
            return@withLock false
        }

        val trainNoText = trainNo.toString()
        // Admission state and its outbox row must commit together. Otherwise a
        // process death between the two writes could suppress a ping that was
        // never durably queued for upload.
        val outcome = database.withTransaction {
            val prior = dao.getObservationState(trainNoText)?.toAdmissionState() ?: PingAdmissionState()
            val decision = PingAdmissionPolicy.evaluate(
                state = prior,
                observation = PingObservation(
                    cid = cid,
                    lac = lac,
                    mnc = mnc,
                    observedAtMs = observedAtMs,
                    latitude = uploadLatitude,
                    longitude = uploadLongitude,
                    verifiedSampleCount = verifiedSampleCount ?: 0,
                    driftVerification = driftVerification
                ),
                mode = mode
            )
            dao.saveObservationState(decision.state.toEntity(trainNoText))
            if (!decision.enqueue) return@withTransaction false to 0

            val requiredMnc = mnc ?: return@withTransaction false to 0
            dao.insertOutbox(
                TrainPingOutboxEntity(
                    trainNo = trainNoText,
                    cid = cid,
                    lac = lac,
                    mnc = requiredMnc,
                    observedAtMs = observedAtMs,
                    latitudeE4 = decision.latitudeE4,
                    longitudeE4 = decision.longitudeE4
                )
            )

            // Hard local retention bounds protect storage while offline.
            dao.deleteOlderThan(System.currentTimeMillis() - MAX_AGE_MS)
            dao.retainNewest(MAX_PENDING_ROWS)
            true to dao.outboxCount()
        }

        if (!outcome.first) return@withLock false
        when {
            outcome.second >= URGENT_BATCH_THRESHOLD ->
                PingSyncScheduler.enqueue(appContext, urgent = true)
            outcome.second >= NORMAL_BATCH_THRESHOLD ->
                PingSyncScheduler.enqueue(appContext, urgent = false)
        }
        true
    }

    suspend fun flushAtTripEnd() {
        if (dao.outboxCount() > 0) PingSyncScheduler.enqueue(appContext, urgent = true)
    }

    suspend fun clearPending() = mutex.withLock { dao.clearOutbox() }
    suspend fun stripPendingGpsCoordinates() = mutex.withLock { dao.stripGpsCoordinates() }

    private fun TrainPingObservationStateEntity.toAdmissionState() = PingAdmissionState(
        lastCid = lastCid,
        lastLac = lastLac,
        lastMnc = lastMnc,
        seenCount = seenCount,
        lastSeenEpoch = lastSeenEpoch,
        lastEnqueuedAtMs = lastEnqueuedAtMs,
        lastLatitudeE4 = lastLatitudeE4,
        lastLongitudeE4 = lastLongitudeE4,
        hourWindowStartMs = hourWindowStartMs,
        hourCount = hourCount,
        tripCount = tripCount
    )

    private fun PingAdmissionState.toEntity(trainNo: String) = TrainPingObservationStateEntity(
        trainNo = trainNo,
        lastCid = lastCid,
        lastLac = lastLac,
        lastMnc = lastMnc,
        seenCount = seenCount,
        lastSeenEpoch = lastSeenEpoch,
        lastEnqueuedAtMs = lastEnqueuedAtMs,
        lastLatitudeE4 = lastLatitudeE4,
        lastLongitudeE4 = lastLongitudeE4,
        hourWindowStartMs = hourWindowStartMs,
        hourCount = hourCount,
        tripCount = tripCount
    )

    companion object {
        private const val TAG = "TrainPingRepository"
        const val NORMAL_BATCH_THRESHOLD = 20
        const val URGENT_BATCH_THRESHOLD = 500
        const val MAX_PENDING_ROWS = 500
        const val MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
