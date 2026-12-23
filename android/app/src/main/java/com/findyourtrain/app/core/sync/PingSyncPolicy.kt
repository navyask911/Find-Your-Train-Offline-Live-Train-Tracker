package com.findyourtrain.app.core.sync

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class PingSyncMode {
    CONSERVATIVE,
    BALANCED,
    OFF;

    companion object {
        fun fromKey(value: String?): PingSyncMode =
            values().firstOrNull { it.name.equals(value, ignoreCase = true) } ?: BALANCED
    }
}

data class PingModePolicy(
    val minimumIntervalMs: Long,
    val maximumPerHour: Int,
    val maximumPerTrip: Int,
    val movementThresholdMeters: Double,
    val confidenceThreshold: Int,
    val gpsDivergenceRadiusMeters: Double,
    val matureTowerGpsVerificationIntervalMs: Long
)

fun PingSyncMode.policy(): PingModePolicy = when (this) {
    PingSyncMode.CONSERVATIVE -> PingModePolicy(
        15 * 60_000L, 4, 60, 500.0, 8, 1_500.0, 30 * 60_000L
    )
    PingSyncMode.BALANCED -> PingModePolicy(
        5 * 60_000L, 12, 180, 300.0, 5, 1_000.0, 15 * 60_000L
    )
    PingSyncMode.OFF -> PingModePolicy(
        minimumIntervalMs = Long.MAX_VALUE,
        maximumPerHour = 0,
        maximumPerTrip = 0,
        movementThresholdMeters = Double.MAX_VALUE,
        confidenceThreshold = 5,
        gpsDivergenceRadiusMeters = 1_000.0,
        matureTowerGpsVerificationIntervalMs = 30 * 60_000L
    )
}

data class PingAdmissionState(
    val lastCid: Int? = null,
    val lastLac: Int? = null,
    val lastMnc: Int? = null,
    val seenCount: Int = 0,
    val lastSeenEpoch: Long = 0L,
    val lastEnqueuedAtMs: Long = 0L,
    val lastLatitudeE4: Int? = null,
    val lastLongitudeE4: Int? = null,
    val hourWindowStartMs: Long = 0L,
    val hourCount: Int = 0,
    val tripCount: Int = 0
)

data class PingObservation(
    val cid: Int,
    val lac: Int,
    val mnc: Int?,
    val observedAtMs: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val verifiedSampleCount: Int = 0,
    val driftVerification: Boolean = false
)

data class PingAdmissionResult(
    val enqueue: Boolean,
    val reason: String,
    val state: PingAdmissionState,
    val latitudeE4: Int? = null,
    val longitudeE4: Int? = null
)

/** Pure admission rules shared by tracking code and unit tests. */
object PingAdmissionPolicy {
    private const val HOUR_MS = 60 * 60_000L
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun shouldSampleGps(sampleCount: Int?, mode: PingSyncMode): Boolean =
        sampleCount == null || sampleCount < mode.policy().confidenceThreshold

    /**
     * A mature tower still needs an occasional single GPS fix to discover drift.
     * The service calls this from a one-minute checker and stops the listener
     * again after the verification callback.
     */
    fun shouldVerifyMatureTower(
        sampleCount: Int?,
        lastGpsSampleAtMs: Long,
        nowMs: Long,
        mode: PingSyncMode
    ): Boolean {
        val confidenceThreshold = mode.policy().confidenceThreshold
        if (sampleCount == null || sampleCount < confidenceThreshold || nowMs <= 0L) return false
        if (lastGpsSampleAtMs <= 0L) return true
        if (nowMs < lastGpsSampleAtMs) return false
        return nowMs - lastGpsSampleAtMs >= mode.policy().matureTowerGpsVerificationIntervalMs
    }

    fun distanceMeters(
        firstLatitude: Double,
        firstLongitude: Double,
        secondLatitude: Double,
        secondLongitude: Double
    ): Double {
        val lat1 = Math.toRadians(firstLatitude)
        val lat2 = Math.toRadians(secondLatitude)
        val deltaLat = Math.toRadians(secondLatitude - firstLatitude)
        val deltaLon = Math.toRadians(secondLongitude - firstLongitude)
        val a = sin(deltaLat / 2) * sin(deltaLat / 2) +
            cos(lat1) * cos(lat2) * sin(deltaLon / 2) * sin(deltaLon / 2)
        return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt((1 - a).coerceAtLeast(0.0)))
    }

    fun quantizeCoordinate(value: Double, minimum: Double, maximum: Double): Int? {
        if (!value.isFinite() || value !in minimum..maximum) return null
        return (value * 10_000.0).roundToInt()
    }

    fun evaluate(
        state: PingAdmissionState,
        observation: PingObservation,
        mode: PingSyncMode
    ): PingAdmissionResult {
        val mnc = observation.mnc
        if (mnc == null || mnc !in 0..999) {
            return PingAdmissionResult(false, "missing_or_invalid_mnc", state)
        }
        if (observation.cid < 0 || observation.lac < 0 || observation.observedAtMs <= 0L) {
            return PingAdmissionResult(false, "invalid_cell_or_time", state)
        }
        if (mode == PingSyncMode.OFF) {
            return PingAdmissionResult(false, "sync_disabled", state)
        }

        val latitudeE4 = observation.latitude?.let { quantizeCoordinate(it, -90.0, 90.0) }
        val longitudeE4 = observation.longitude?.let { quantizeCoordinate(it, -180.0, 180.0) }
        val hasValidCoordinates = latitudeE4 != null && longitudeE4 != null
        val now = observation.observedAtMs
        val sameCell = state.lastCid == observation.cid &&
            state.lastLac == observation.lac &&
            state.lastMnc == mnc
        val hasAnchor = state.lastLatitudeE4 != null && state.lastLongitudeE4 != null
        val displacementMeters = if (hasValidCoordinates && hasAnchor) {
            distanceMeters(
                state.lastLatitudeE4!! / 10_000.0,
                state.lastLongitudeE4!! / 10_000.0,
                latitudeE4!! / 10_000.0,
                longitudeE4!! / 10_000.0
            )
        } else 0.0
        val movedEnough = displacementMeters >= mode.policy().movementThresholdMeters
        val duplicateState = if (sameCell) {
            state.copy(seenCount = state.seenCount + 1, lastSeenEpoch = now / 1_000L)
        } else state

        val firstLowConfidenceGpsFix = sameCell && hasValidCoordinates && !hasAnchor &&
            (observation.verifiedSampleCount < mode.policy().confidenceThreshold ||
                observation.driftVerification)
        if (sameCell && !movedEnough && !firstLowConfidenceGpsFix && !observation.driftVerification) {
            return PingAdmissionResult(false, "duplicate_cell_below_movement_gate", duplicateState)
        }

        val hourExpired = state.hourWindowStartMs <= 0L ||
            now < state.hourWindowStartMs ||
            now - state.hourWindowStartMs >= HOUR_MS
        val hourWindowStart = if (hourExpired) now else state.hourWindowStartMs
        val currentHourCount = if (hourExpired) 0 else state.hourCount
        val policy = mode.policy()
        val isPriorityCoordinateFix = firstLowConfidenceGpsFix || observation.driftVerification
        if (!isPriorityCoordinateFix && state.lastEnqueuedAtMs > 0L &&
            (now < state.lastEnqueuedAtMs || now - state.lastEnqueuedAtMs < policy.minimumIntervalMs)
        ) {
            // Do not change last-recorded-cell identity when the observation
            // was rate-limited; a later event for that cell must still be eligible.
            return PingAdmissionResult(
                false, "minimum_interval",
                duplicateState.copy(hourWindowStartMs = hourWindowStart, hourCount = currentHourCount)
            )
        }
        if (currentHourCount >= policy.maximumPerHour || state.tripCount >= policy.maximumPerTrip) {
            return PingAdmissionResult(
                false, "user_ping_limit",
                duplicateState.copy(hourWindowStartMs = hourWindowStart, hourCount = currentHourCount)
            )
        }

        // A verified tower suppresses routine GPS coordinates even on a cell
        // handover; include GPS only while confidence is low or drift is detected.
        val includeCoordinates = hasValidCoordinates &&
            (observation.verifiedSampleCount < policy.confidenceThreshold ||
                observation.driftVerification)
        val admittedState = state.copy(
            lastCid = observation.cid,
            lastLac = observation.lac,
            lastMnc = mnc,
            seenCount = if (sameCell) state.seenCount + 1 else 1,
            lastSeenEpoch = now / 1_000L,
            lastEnqueuedAtMs = now,
            lastLatitudeE4 = if (includeCoordinates) latitudeE4 else if (sameCell) state.lastLatitudeE4 else null,
            lastLongitudeE4 = if (includeCoordinates) longitudeE4 else if (sameCell) state.lastLongitudeE4 else null,
            hourWindowStartMs = hourWindowStart,
            hourCount = currentHourCount + 1,
            tripCount = state.tripCount + 1
        )
        return PingAdmissionResult(
            enqueue = true,
            reason = "admitted",
            state = admittedState,
            latitudeE4 = if (includeCoordinates) latitudeE4 else null,
            longitudeE4 = if (includeCoordinates) longitudeE4 else null
        )
    }
}


/** Last local guard before a train ping can enter the durable upload outbox. */
object TrainPingSanityPolicy {
    const val MAX_SPEED_KMH = 160.0
    const val MAX_CORRIDOR_DISTANCE_METERS = 200.0

    fun rejectionReason(
        impliedSpeedKmh: Double?,
        latitude: Double?,
        longitude: Double?,
        corridorDistanceMeters: Double?
    ): String? {
        if (impliedSpeedKmh != null &&
            (!impliedSpeedKmh.isFinite() || impliedSpeedKmh < 0.0 || impliedSpeedKmh > MAX_SPEED_KMH)
        ) return "speed_out_of_range"

        // A null/null pair is an intentional Cell-ID-only observation.
        if (latitude == null && longitude == null) return null
        if (latitude == null || longitude == null) return "invalid_coordinate_pair"
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return "outside_route_corridor"
        if (corridorDistanceMeters == null || !corridorDistanceMeters.isFinite() ||
            corridorDistanceMeters < 0.0 || corridorDistanceMeters > MAX_CORRIDOR_DISTANCE_METERS
        ) return "outside_route_corridor"
        return null
    }
}
