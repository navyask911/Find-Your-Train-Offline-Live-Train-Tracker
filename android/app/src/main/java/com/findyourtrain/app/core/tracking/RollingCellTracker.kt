package com.findyourtrain.app.core.tracking

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CellPing(
    val cid: Int,
    val lac: Int,
    val mnc: Int,
    val signalDbm: Int,
    val routeSegmentId: Int,
    val offsetKm: Double,
    val totalTrainKm: Double,
    val timestampMs: Long
)

enum class TravelDirection { FORWARD, REVERSE, INDETERMINATE }
enum class AlarmMode { DISTANCE_KM, TIME_MIN }

data class SequenceEstimate(
    val direction: TravelDirection,
    val speedKmh: Int,
    val currentKm: Double,
    val confidenceLabel: String
)

data class DestinationAlarmConfig(
    val trainNo: Int,
    val stationCode: String,
    val stationName: String,
    val targetDistanceKm: Double,
    val mode: AlarmMode,
    val threshold: Int,
    val active: Boolean = true
)

/**
 * Pure Kotlin tracking math for Find Your Train:
 * - Rolling 5-cell handover buffer to infer travel direction and speed.
 * - Dead-reckoning fallback in rural dead zones with no towers.
 * - Destination alarm evaluation by remaining distance (km) or ETA (min).
 */
class RollingCellTracker(private val maxBufferSize: Int = 5) {
    private val buffer = ArrayDeque<CellPing>()

    @Synchronized
    fun push(ping: CellPing): List<CellPing> {
        buffer.addLast(ping)
        while (buffer.size > maxBufferSize) {
            buffer.removeFirst()
        }
        return buffer.toList()
    }

    @Synchronized
    fun snapshot(): List<CellPing> = buffer.toList()

    @Synchronized
    fun clear() = buffer.clear()

    @Synchronized
    fun analyze(defaultSpeedKmh: Int = 62): SequenceEstimate {
        if (buffer.isEmpty()) {
            return SequenceEstimate(TravelDirection.INDETERMINATE, 0, 0.0, "Low")
        }
        val latest = buffer.last()
        if (buffer.size == 1) {
            return SequenceEstimate(
                TravelDirection.INDETERMINATE,
                defaultSpeedKmh,
                latest.totalTrainKm,
                "Low"
            )
        }

        var forwardSteps = 0
        var reverseSteps = 0
        var speedSum = 0.0
        var speedSamples = 0

        val items = buffer.toList()
        for (i in 1 until items.size) {
            val prev = items[i - 1]
            val curr = items[i]
            val deltaKm = curr.totalTrainKm - prev.totalTrainKm
            val deltaHrs = (curr.timestampMs - prev.timestampMs) / 3_600_000.0

            if (deltaKm > 0.2) forwardSteps++
            else if (deltaKm < -0.2) reverseSteps++

            if (deltaHrs > 0.0 && abs(deltaKm) > 0.1) {
                val sampleSpeed = abs(deltaKm) / deltaHrs
                if (sampleSpeed in 10.0..160.0) {
                    speedSum += sampleSpeed
                    speedSamples++
                }
            }
        }

        val direction = when {
            forwardSteps > reverseSteps -> TravelDirection.FORWARD
            reverseSteps > forwardSteps -> TravelDirection.REVERSE
            else -> TravelDirection.INDETERMINATE
        }

        val speedKmh = if (speedSamples > 0) (speedSum / speedSamples).roundToInt() else defaultSpeedKmh
        val confidence = when {
            items.size >= 4 && (forwardSteps >= 3 || reverseSteps >= 3) -> "High"
            items.size >= 2 -> "Medium"
            else -> "Low"
        }

        return SequenceEstimate(direction, speedKmh, latest.totalTrainKm, confidence)
    }

    companion object {
        fun extrapolateDeadReckoningKm(
            lastKnownKm: Double,
            elapsedMinutes: Double,
            avgSegmentSpeedKmh: Int,
            maxRouteKm: Double
        ): Double {
            val safeElapsed = max(0.0, elapsedMinutes)
            val safeSpeed = avgSegmentSpeedKmh.coerceIn(20, 130)
            val deltaKm = (safeElapsed / 60.0) * safeSpeed
            return min(maxRouteKm, max(0.0, lastKnownKm + deltaKm))
        }

        fun estimateRemainingMinutes(
            currentKm: Double,
            targetKm: Double,
            speedKmh: Int
        ): Int {
            val remainingKm = max(0.0, targetKm - currentKm)
            if (remainingKm <= 0.0) return 0
            val safeSpeed = max(25, speedKmh)
            return ((remainingKm / safeSpeed) * 60.0).roundToInt()
        }

        fun shouldTriggerAlarm(
            alarm: DestinationAlarmConfig,
            currentKm: Double,
            speedKmh: Int
        ): Boolean {
            if (!alarm.active) return false
            val remainingKm = max(0.0, alarm.targetDistanceKm - currentKm)
            return when (alarm.mode) {
                AlarmMode.DISTANCE_KM -> remainingKm <= alarm.threshold
                AlarmMode.TIME_MIN -> estimateRemainingMinutes(
                    currentKm, alarm.targetDistanceKm, speedKmh
                ) <= alarm.threshold
            }
        }
    }
}
