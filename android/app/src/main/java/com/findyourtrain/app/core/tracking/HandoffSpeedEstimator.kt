package com.findyourtrain.app.core.tracking

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A cell tower whose coordinates came from a local, verified tower record.
 *
 * Coordinates are nullable because not every observed cell has a locally
 * verified position. The estimator never invents coordinates for an unknown
 * tower.
 */
data class TowerLocation(
    val cellId: String,
    val latitude: Double?,
    val longitude: Double?
) {
    val hasValidCoordinates: Boolean
        get() = !cellId.isBlank() &&
            latitude?.let { it.isFinite() && it in -90.0..90.0 } == true &&
            longitude?.let { it.isFinite() && it in -180.0..180.0 } == true
}

/**
 * Pure Kotlin handoff-speed estimator.
 *
 * Each sample is the average ground speed between two locally verified tower
 * coordinates over the observed handoff interval. A bounded rolling median
 * suppresses a single implausible transition without needing network data.
 */
class HandoffSpeedEstimator(
    private val maxTransitions: Int = DEFAULT_MAX_TRANSITIONS
) {
    private val recentSpeedsKmh = ArrayDeque<Double>()

    init {
        require(maxTransitions > 0) { "At least one handoff sample must be retained." }
    }

    /**
     * Compute one transition speed in km/h.
     *
     * Returns null for invalid tower data or non-positive elapsed time.
     * Re-observing the same tower or identical valid coordinates is a valid
     * zero-speed observation.
     */
    fun computeSpeed(
        lastTower: TowerLocation,
        currentTower: TowerLocation,
        elapsedMs: Long
    ): Double? {
        if (elapsedMs <= 0L ||
            !lastTower.hasValidCoordinates ||
            !currentTower.hasValidCoordinates
        ) {
            return null
        }

        if (lastTower.cellId == currentTower.cellId ||
            (lastTower.latitude == currentTower.latitude &&
                lastTower.longitude == currentTower.longitude)
        ) {
            return 0.0
        }

        val distanceMeters = haversineMeters(
            lastTower.latitude!!,
            lastTower.longitude!!,
            currentTower.latitude!!,
            currentTower.longitude!!
        )
        val elapsedSeconds = elapsedMs / 1_000.0
        val speedKmh = (distanceMeters / elapsedSeconds) * 3.6
        return speedKmh.takeIf { it.isFinite() && it >= 0.0 }
    }

    /**
     * Record one valid transition and return the current median speed.
     * Invalid samples are ignored and do not evict a valid sample.
     */
    @Synchronized
    fun recordTransition(
        lastTower: TowerLocation,
        currentTower: TowerLocation,
        elapsedMs: Long
    ): Double? {
        val speedKmh = computeSpeed(lastTower, currentTower, elapsedMs) ?: return smoothedSpeedKmh
        recentSpeedsKmh.addLast(speedKmh)
        while (recentSpeedsKmh.size > maxTransitions) {
            recentSpeedsKmh.removeFirst()
        }
        return smoothedSpeedKmh
    }

    /** Median of recent valid handoffs, clamped to the supported rail-speed range. */
    @get:Synchronized
    val smoothedSpeedKmh: Double?
        get() {
            if (recentSpeedsKmh.isEmpty()) return null
            val sorted = recentSpeedsKmh.sorted()
            val middle = sorted.size / 2
            val median = if (sorted.size % 2 == 0) {
                (sorted[middle - 1] + sorted[middle]) / 2.0
            } else {
                sorted[middle]
            }
            return median.coerceIn(MIN_RAIL_SPEED_KMH, MAX_RAIL_SPEED_KMH)
        }

    @get:Synchronized
    val recentTransitionCount: Int
        get() = recentSpeedsKmh.size

    @Synchronized
    fun reset() {
        recentSpeedsKmh.clear()
    }

    private fun haversineMeters(
        latitude1: Double,
        longitude1: Double,
        latitude2: Double,
        longitude2: Double
    ): Double {
        val lat1 = Math.toRadians(latitude1)
        val lat2 = Math.toRadians(latitude2)
        val deltaLat = lat2 - lat1
        val deltaLon = Math.toRadians(longitude2 - longitude1)
        val sinHalfLat = sin(deltaLat / 2.0)
        val sinHalfLon = sin(deltaLon / 2.0)
        val a = sinHalfLat.pow(2.0) +
            cos(lat1) * cos(lat2) * sinHalfLon.pow(2.0)
        val centralAngle = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        return EARTH_RADIUS_METERS * centralAngle
    }

    companion object {
        const val DEFAULT_MAX_TRANSITIONS = 7
        const val MIN_RAIL_SPEED_KMH = 0.0
        const val MAX_RAIL_SPEED_KMH = 160.0
        private const val EARTH_RADIUS_METERS = 6_371_008.8
    }
}
