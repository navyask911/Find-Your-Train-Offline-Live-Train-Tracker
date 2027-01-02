package com.findyourtrain.app.data.timetable

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class TimetableSchedulePoint(
    val stationCode: String,
    val stationName: String,
    val arrivalMin: Int,
    val departureMin: Int,
    val distanceKm: Double,
    val stopSequence: Int = 0
)

data class TimetablePositionEstimate(
    val distanceKm: Double,
    val stationCode: String,
    val nextStationCode: String?,
    val progressFraction: Float
)

/**
 * Estimates the train's position only while its DataMeet scheduled run is active.
 * The service day is interpreted in Indian Standard Time; minutes greater than
 * 1440 naturally represent overnight stops on the following calendar day.
 */
object TimetablePositionEstimator {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    fun estimate(
        stops: List<TimetableSchedulePoint>,
        runDays: Int,
        nowMs: Long,
        zoneId: ZoneId = IST
    ): TimetablePositionEstimate? {
        if (stops.size < 2 || runDays == 0) return null
        // The timetable stop sequence is authoritative route order. Distance values
        // can be stale/non-monotonic and must not reorder station/time events.
        val ordered = if (stops.all { it.stopSequence > 0 }) {
            stops.sortedBy { it.stopSequence }
        } else {
            stops
        }
        if (ordered.any { !it.distanceKm.isFinite() }) return null

        val now = Instant.ofEpochMilli(nowMs)
        val today = now.atZone(zoneId).toLocalDate()
        // An overnight train may have departed on the previous service day.
        for (serviceDate in listOf(today, today.minusDays(1))) {
            val dayBit = 1 shl (serviceDate.dayOfWeek.value - 1)
            if ((runDays and dayBit) == 0) continue

            val serviceStart = serviceDate.atStartOfDay(zoneId).toInstant()
            val minuteOfServiceDay = Duration.between(serviceStart, now).toMillis() / 60_000.0
            val arrivals = ordered.map { point ->
                (point.arrivalMin.takeIf { it >= 0 } ?: point.departureMin).toDouble()
            }.toMutableList()
            val departures = ordered.mapIndexed { index, point ->
                (point.departureMin.takeIf { it >= 0 } ?: point.arrivalMin).toDouble()
                    .let { value -> if (value < arrivals[index]) value + 1440.0 else value }
            }.toMutableList()

            // Be tolerant of source rows that wrapped a next-day time without a day offset.
            for (index in 1 until ordered.size) {
                while (arrivals[index] < departures[index - 1]) arrivals[index] += 1440.0
                if (departures[index] < arrivals[index]) departures[index] += 1440.0
            }

            val firstDeparture = departures.first()
            val lastArrival = arrivals.last()
            if (minuteOfServiceDay < firstDeparture || minuteOfServiceDay > lastArrival) continue

            for (index in ordered.indices) {
                val arrival = arrivals[index]
                val departure = departures[index]
                if (minuteOfServiceDay in arrival..departure) {
                    return TimetablePositionEstimate(
                        distanceKm = ordered[index].distanceKm,
                        stationCode = ordered[index].stationCode,
                        nextStationCode = ordered.getOrNull(index + 1)?.stationCode,
                        progressFraction = routeFraction(ordered, ordered[index].distanceKm)
                    )
                }

                val next = ordered.getOrNull(index + 1) ?: continue
                val nextArrival = arrivals[index + 1]
                if (minuteOfServiceDay >= departure && minuteOfServiceDay <= nextArrival) {
                    val duration = (nextArrival - departure).coerceAtLeast(1.0)
                    val fraction = ((minuteOfServiceDay - departure) / duration).coerceIn(0.0, 1.0)
                    val distance = ordered[index].distanceKm +
                        (next.distanceKm - ordered[index].distanceKm) * fraction
                    return TimetablePositionEstimate(
                        distanceKm = distance,
                        stationCode = if (fraction < 0.5) ordered[index].stationCode else next.stationCode,
                        nextStationCode = next.stationCode,
                        progressFraction = routeFraction(ordered, distance)
                    )
                }
            }
        }
        return null
    }

    private fun routeFraction(stops: List<TimetableSchedulePoint>, distanceKm: Double): Float {
        val start = stops.first().distanceKm
        val end = stops.last().distanceKm
        return if (end <= start) 0f else ((distanceKm - start) / (end - start)).toFloat().coerceIn(0f, 1f)
    }
}
