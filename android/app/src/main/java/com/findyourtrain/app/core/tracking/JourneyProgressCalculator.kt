package com.findyourtrain.app.core.tracking

import kotlin.math.roundToInt

/**
 * One scheduled stop used for local journey progress calculations.
 *
 * Schedule times are minutes since the service-day midnight. Values >= 1440
 * encode explicit day offsets (for example 01:00 +2d == 2940). A value in the
 * range 0..1439 that moves backwards relative to the previous stop is treated
 * as a midnight crossing and lifted to the next service day.
 */
data class JourneyProgressStop(
    val arrivalMin: Int? = null,
    val departureMin: Int? = null,
    val distanceKm: Double? = null
)

data class JourneyProgressSummary(
    val completedStops: Int,
    val remainingStops: Int,
    val totalStops: Int,
    val totalRouteDistanceKm: Double?,
    val progressPercent: Int,
    val dayNumber: Int
)

/**
 * Pure Kotlin, offline-only route progress and schedule day-offset calculator.
 *
 * currentStopIndex refers to the last route stop reached/left on the current
 * segment. Index 0 is the origin (0%); the final stop index is the terminus
 * (100%). Distance progress is preferred whenever both route endpoints and
 * the current distance are finite; otherwise progress falls back to stop index.
 */
object JourneyProgressCalculator {
    private const val MINUTES_PER_DAY = 24L * 60L
    private val SCHEDULE_TIME_PATTERN =
        Regex("""^([01]\d|2[0-3]):([0-5]\d)(?:\s+\+(\d{1,6})d)?$""")

    fun calculate(
        stops: List<JourneyProgressStop>,
        currentStopIndex: Int,
        currentDistanceKm: Double? = null
    ): JourneyProgressSummary {
        val totalStops = stops.size
        if (totalStops == 0) {
            return JourneyProgressSummary(
                completedStops = 0,
                remainingStops = 0,
                totalStops = 0,
                totalRouteDistanceKm = null,
                progressPercent = 0,
                dayNumber = 1
            )
        }

        val lastIndex = totalStops - 1
        val safeIndex = currentStopIndex.coerceIn(0, lastIndex)
        val atTerminus = totalStops > 1 && currentStopIndex >= lastIndex
        val completedStops = if (atTerminus) totalStops else safeIndex
        val remainingStops = (totalStops - completedStops).coerceAtLeast(0)
        val routeDistance = routeDistance(stops)

        val distanceProgress = routeDistance?.let { totalDistance ->
            val startDistance = stops.first().distanceKm
            val currentDistance = currentDistanceKm
            if (
                totalDistance > 0.0 &&
                startDistance != null &&
                currentDistance != null &&
                startDistance.isFinite() &&
                currentDistance.isFinite()
            ) {
                (((currentDistance - startDistance) / totalDistance) * 100.0)
                    .roundToProgressPercent()
            } else {
                null
            }
        }

        val fallbackProgress = if (lastIndex == 0) {
            0
        } else {
            ((safeIndex.toDouble() / lastIndex.toDouble()) * 100.0)
                .roundToProgressPercent()
        }
        val progressPercent = when {
            atTerminus -> 100
            distanceProgress != null -> distanceProgress
            else -> fallbackProgress
        }.coerceIn(0, 100)

        val dayNumber = resolveDayNumbers(stops).getOrNull(safeIndex) ?: 1

        return JourneyProgressSummary(
            completedStops = completedStops,
            remainingStops = remainingStops,
            totalStops = totalStops,
            totalRouteDistanceKm = routeDistance,
            progressPercent = progressPercent,
            dayNumber = dayNumber
        )
    }

    /**
     * Resolves a 1-based journey day for each stop in route order.
     * Missing times inherit the previous known service time/day.
     */
    fun resolveDayNumbers(stops: List<JourneyProgressStop>): List<Int> {
        if (stops.isEmpty()) return emptyList()

        var previousEventMinute: Long? = null
        return stops.map { stop ->
            val rawArrival = stop.arrivalMin?.takeIf { it >= 0 }?.toLong()
            val rawDeparture = stop.departureMin?.takeIf { it >= 0 }?.toLong()

            var arrival = rawArrival?.let {
                liftToNotBefore(it, previousEventMinute)
            }
            var departure = rawDeparture?.let {
                liftToNotBefore(it, arrival ?: previousEventMinute)
            }

            if (arrival == null) arrival = departure
            if (departure == null) departure = arrival

            val effectiveMinute = arrival ?: departure ?: previousEventMinute ?: 0L
            previousEventMinute = departure ?: arrival ?: previousEventMinute

            (Math.floorDiv(effectiveMinute, MINUTES_PER_DAY) + 1L)
                .coerceAtLeast(1L)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
        }
    }

    /**
     * Parses a timetable marker such as "23:55", "00:15 +1d", or "01:00 +2d"
     * to minutes since service-day midnight. Invalid/missing values return null.
     */
    fun parseScheduledMinute(value: String?): Int? {
        val normalized = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = SCHEDULE_TIME_PATTERN.matchEntire(normalized) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        val dayOffset = match.groupValues[3].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        val total = dayOffset * MINUTES_PER_DAY + hour * 60L + minute
        return total.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt()
    }

    private fun routeDistance(stops: List<JourneyProgressStop>): Double? {
        if (stops.size < 2) return null
        val first = stops.first().distanceKm?.takeIf { it.isFinite() } ?: return null
        val last = stops.last().distanceKm?.takeIf { it.isFinite() } ?: return null
        val distance = last - first
        return distance.takeIf { it.isFinite() && it >= 0.0 }
    }

    private fun liftToNotBefore(value: Long, minimum: Long?): Long {
        if (minimum == null || value >= minimum) return value
        val missingMinutes = minimum - value
        val daysToAdd = (missingMinutes + MINUTES_PER_DAY - 1L) / MINUTES_PER_DAY
        return value + daysToAdd * MINUTES_PER_DAY
    }

    private fun Double.roundToProgressPercent(): Int =
        roundToInt().coerceIn(0, 100)
}
