package com.findyourtrain.app.core.tracking

import kotlin.math.roundToInt

/**
 * A route station expressed as a cumulative distance remaining from the train's
 * current position. Distances are local timetable data; this calculator never
 * performs network access or writes tracking data.
 */
data class UpcomingStationDistance(
    val stationCode: String,
    val stationName: String,
    val remainingDistanceKm: Double
)

/** Local prediction for the arrival at one upcoming timetable station. */
data class StationEtaPrediction(
    val stationCode: String,
    val stationName: String,
    val etaMinutesFromNow: Int,
    val projectedDelayMinutes: Int
)

/**
 * Produces bounded, on-device station ETAs from the current schedule variance,
 * remaining route distances, and the smoothed cellular-handoff speed.
 *
 * [DEFAULT_SPEED_KMH] is both the schedule reference pace and the fallback
 * when the handoff estimator has no usable positive sample. A faster observed
 * pace gradually reduces a positive delay; a slower pace increases it.
 */
object EtaCalculator {
    const val DEFAULT_SPEED_KMH = 62.0
    const val MIN_SPEED_KMH = 15.0
    const val MAX_SPEED_KMH = 160.0
    const val MIN_DELAY_MINUTES = -120
    const val MAX_DELAY_MINUTES = 360
    const val MAX_ETA_MINUTES = 1_440
    const val MAX_REMAINING_DISTANCE_KM = 2_000.0
    const val MAX_UPCOMING_STATIONS = 5

    fun calculate(
        currentDelayMinutes: Int,
        upcomingStations: List<UpcomingStationDistance>,
        smoothedHandoffSpeedKmh: Double?
    ): List<StationEtaPrediction> {
        if (upcomingStations.isEmpty()) return emptyList()

        val effectiveSpeedKmh = smoothedHandoffSpeedKmh
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.coerceIn(MIN_SPEED_KMH, MAX_SPEED_KMH)
            ?: DEFAULT_SPEED_KMH
        val boundedCurrentDelay = currentDelayMinutes.coerceIn(
            MIN_DELAY_MINUTES,
            MAX_DELAY_MINUTES
        )

        return upcomingStations.asSequence()
            .filter {
                it.stationCode.isNotBlank() &&
                    it.stationName.isNotBlank() &&
                    it.remainingDistanceKm.isFinite()
            }
            .sortedBy { it.remainingDistanceKm.coerceAtLeast(0.0) }
            .take(MAX_UPCOMING_STATIONS)
            .map { station ->
                val remainingKm = station.remainingDistanceKm.coerceIn(
                    0.0,
                    MAX_REMAINING_DISTANCE_KM
                )
                val referenceTravelMinutes =
                    remainingKm / DEFAULT_SPEED_KMH * MINUTES_PER_HOUR
                val handoffTravelMinutes =
                    remainingKm / effectiveSpeedKmh * MINUTES_PER_HOUR

                val projectedDelay = (
                    boundedCurrentDelay + handoffTravelMinutes - referenceTravelMinutes
                ).roundToInt().coerceIn(MIN_DELAY_MINUTES, MAX_DELAY_MINUTES)
                val etaMinutes = (referenceTravelMinutes + projectedDelay)
                    .roundToInt()
                    .coerceIn(0, MAX_ETA_MINUTES)

                StationEtaPrediction(
                    stationCode = station.stationCode,
                    stationName = station.stationName,
                    etaMinutesFromNow = etaMinutes,
                    projectedDelayMinutes = projectedDelay
                )
            }
            .toList()
    }

    private const val MINUTES_PER_HOUR = 60.0
}
