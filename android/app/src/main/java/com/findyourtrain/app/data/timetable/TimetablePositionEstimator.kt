package com.findyourtrain.app.data.timetable

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

data class TimetableSchedulePoint(
    val stationCode: String,
    val stationName: String,
    /**
     * Minutes from service-day midnight, including the schedule day offset.
     * For example, 08:30 on Day 2 is 1_950 (1 * 1_440 + 510).
     */
    val arrivalMin: Int,
    val departureMin: Int,
    val distanceKm: Double,
    val stopSequence: Int = 0
)

enum class TimetableRunState {
    NOT_SCHEDULED,
    NOT_YET_DEPARTED,
    IN_PROGRESS,
    ARRIVED
}

data class TimetablePositionEstimate(
    val distanceKm: Double,
    val stationCode: String,
    val nextStationCode: String?,
    val progressFraction: Float,
    val state: TimetableRunState,
    val elapsedJourneyMinutes: Long,
    val journeyDurationMinutes: Long,
    /** Minutes until origin departure, or minutes until the next scheduled stop. */
    val minutesRemaining: Long?,
    /** Fraction between the current pair of scheduled stops (zero during a halt). */
    val segmentFraction: Float
)

data class JourneyStartRunOption(
    val originDepartureDate: LocalDate,
    /** Day number counted from the current date: today is Day 1, yesterday Day 2, etc. */
    val dayNumber: Int,
    val daysAgo: Long,
    val label: String
)

private data class ElapsedScheduleStop(
    val point: TimetableSchedulePoint,
    val arrivalAbsoluteMin: Long,
    val departureAbsoluteMin: Long
)

private data class ElapsedSchedule(
    val stops: List<ElapsedScheduleStop>,
    val originDepartureAbsoluteMin: Long,
    val originDepartureClockMin: Long,
    val totalJourneyMinutes: Long,
    val journeyDayCount: Int
)

/**
 * A timetable train number can have several concurrent physical instances.
 * Each instance is identified by (train number, origin departure date).
 *
 * Stop times are first lifted to monotonically increasing service-day minutes,
 * then converted to elapsed minutes relative to the origin departure event.
 * This preserves explicit day offsets and also tolerates older rows whose clock
 * values wrapped at midnight without carrying an offset.
 */
object TimetablePositionEstimator {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private const val MINUTES_PER_DAY = 1_440L

    fun estimate(
        stops: List<TimetableSchedulePoint>,
        runDays: Int,
        journeyStartDate: LocalDate,
        nowMs: Long,
        zoneId: ZoneId = IST
    ): TimetablePositionEstimate? {
        val schedule = buildElapsedSchedule(stops) ?: return null
        val first = schedule.stops.first()
        val last = schedule.stops.last()
        val now = Instant.ofEpochMilli(nowMs)
        val originDepartureDateTime = journeyStartDate
            .atStartOfDay(zoneId)
            .plusMinutes(schedule.originDepartureClockMin)
        val originDepartureInstant = originDepartureDateTime.toInstant()
        val currentElapsedMin = Duration.between(originDepartureInstant, now).toMinutes()

        if (!isScheduledOn(journeyStartDate, runDays)) {
            return estimateAt(
                stop = first,
                nextStop = schedule.stops.getOrNull(1),
                distanceKm = first.point.distanceKm,
                progressFraction = 0f,
                state = TimetableRunState.NOT_SCHEDULED,
                elapsedMinutes = currentElapsedMin,
                totalMinutes = schedule.totalJourneyMinutes,
                minutesRemaining = null,
                segmentFraction = 0f
            )
        }

        if (currentElapsedMin < 0L) {
            return estimateAt(
                stop = first,
                nextStop = schedule.stops.getOrNull(1),
                distanceKm = first.point.distanceKm,
                progressFraction = 0f,
                state = TimetableRunState.NOT_YET_DEPARTED,
                elapsedMinutes = currentElapsedMin,
                totalMinutes = schedule.totalJourneyMinutes,
                minutesRemaining = -currentElapsedMin,
                segmentFraction = 0f
            )
        }

        if (currentElapsedMin >= schedule.totalJourneyMinutes) {
            return estimateAt(
                stop = last,
                nextStop = null,
                distanceKm = last.point.distanceKm,
                progressFraction = 1f,
                state = TimetableRunState.ARRIVED,
                elapsedMinutes = currentElapsedMin,
                totalMinutes = schedule.totalJourneyMinutes,
                minutesRemaining = 0L,
                segmentFraction = 1f
            )
        }

        schedule.stops.forEachIndexed { index, stop ->
            val arrivalElapsed = stop.arrivalAbsoluteMin - schedule.originDepartureAbsoluteMin
            val departureElapsed = stop.departureAbsoluteMin - schedule.originDepartureAbsoluteMin
            val nextStop = schedule.stops.getOrNull(index + 1)

            // A train standing at a scheduled stop remains associated with that station.
            if (currentElapsedMin >= arrivalElapsed && currentElapsedMin < departureElapsed) {
                return estimateAt(
                    stop = stop,
                    nextStop = nextStop,
                    distanceKm = stop.point.distanceKm,
                    progressFraction = routeProgress(schedule, stop.point.distanceKm, currentElapsedMin),
                    state = TimetableRunState.IN_PROGRESS,
                    elapsedMinutes = currentElapsedMin,
                    totalMinutes = schedule.totalJourneyMinutes,
                    minutesRemaining = departureElapsed - currentElapsedMin,
                    segmentFraction = 0f
                )
            }

            if (nextStop != null) {
                val nextArrivalElapsed =
                    nextStop.arrivalAbsoluteMin - schedule.originDepartureAbsoluteMin
                // Exact segment boundaries are [previous departure, next arrival).
                if (currentElapsedMin >= departureElapsed && currentElapsedMin < nextArrivalElapsed) {
                    val segmentDuration = (nextArrivalElapsed - departureElapsed).coerceAtLeast(1L)
                    val fraction = (
                        (currentElapsedMin - departureElapsed).toDouble() / segmentDuration.toDouble()
                        ).coerceIn(0.0, 1.0)
                    val distance = stop.point.distanceKm +
                        (nextStop.point.distanceKm - stop.point.distanceKm) * fraction
                    val nearest = if (fraction < 0.5) stop else nextStop
                    return estimateAt(
                        stop = nearest,
                        nextStop = nextStop,
                        distanceKm = distance,
                        progressFraction = routeProgress(schedule, distance, currentElapsedMin),
                        state = TimetableRunState.IN_PROGRESS,
                        elapsedMinutes = currentElapsedMin,
                        totalMinutes = schedule.totalJourneyMinutes,
                        minutesRemaining = nextArrivalElapsed - currentElapsedMin,
                        segmentFraction = fraction.toFloat()
                    )
                }
            }
        }

        // Malformed or incomplete time rows fail safely to the final scheduled point.
        return estimateAt(
            stop = first,
            nextStop = schedule.stops.getOrNull(1),
            distanceKm = first.point.distanceKm,
            progressFraction = 0f,
            state = TimetableRunState.NOT_SCHEDULED,
            elapsedMinutes = currentElapsedMin,
            totalMinutes = schedule.totalJourneyMinutes,
            minutesRemaining = null,
            segmentFraction = 0f
        )
    }

    /**
     * Returns currently concurrent origin-departure dates, newest first.
     * The route's actual day-offset span and the train's Mon=1 ... Sun=64 mask
     * both constrain the choices; non-running weekdays are omitted.
     */
    fun journeyStartRunOptions(
        stops: List<TimetableSchedulePoint>,
        runDays: Int,
        today: LocalDate,
        zoneId: ZoneId = IST
    ): List<JourneyStartRunOption> {
        val schedule = buildElapsedSchedule(stops) ?: return emptyList()
        if (runDays !in 1..127) return emptyList()
        return (0 until schedule.journeyDayCount).mapNotNull { daysAgo ->
            val date = today.minusDays(daysAgo.toLong())
            if (!isScheduledOn(date, runDays)) return@mapNotNull null
            val dayNumber = daysAgo + 1
            val ageLabel = when (daysAgo) {
                0 -> "Today"
                1 -> "Yesterday"
                else -> "$daysAgo Days Ago"
            }
            JourneyStartRunOption(
                originDepartureDate = date,
                dayNumber = dayNumber,
                daysAgo = daysAgo.toLong(),
                label = "Started $ageLabel (Day $dayNumber)"
            )
        }
    }

    /** True when the origin station's service-day bit is enabled. */
    fun isScheduledOn(date: LocalDate, runDays: Int): Boolean {
        if (runDays !in 1..127) return false
        val bit = 1 shl (date.dayOfWeek.value - 1)
        return (runDays and bit) != 0
    }

    /**
     * Maps a date selected for departure from an intermediate From station back
     * to the date this train instance departed its origin station.
     */
    fun originDepartureDateForStationDeparture(
        stops: List<TimetableSchedulePoint>,
        stationCode: String,
        stationDepartureDate: LocalDate
    ): LocalDate? {
        val schedule = buildElapsedSchedule(stops) ?: return null
        val requested = schedule.stops.firstOrNull {
            it.point.stationCode.equals(stationCode.trim(), ignoreCase = true)
        } ?: return null
        val originServiceDay = Math.floorDiv(schedule.originDepartureAbsoluteMin, MINUTES_PER_DAY)
        val requestedServiceDay = Math.floorDiv(requested.departureAbsoluteMin, MINUTES_PER_DAY)
        return stationDepartureDate.minusDays(requestedServiceDay - originServiceDay)
    }

    /** Resolves the next date on or after [today] matching a Search weekday chip. */
    fun dateForRunDay(today: LocalDate, runDayBit: Int?): LocalDate {
        if (runDayBit == null || runDayBit !in 1..64 || Integer.bitCount(runDayBit) != 1) {
            return today
        }
        return (0L..6L)
            .map(today::plusDays)
            .firstOrNull { date ->
                val dateBit = 1 shl (date.dayOfWeek.value - 1)
                dateBit == runDayBit
            } ?: today
    }

    private fun buildElapsedSchedule(points: List<TimetableSchedulePoint>): ElapsedSchedule? {
        if (points.size < 2) return null
        val ordered = if (points.all { it.stopSequence > 0 }) {
            points.sortedBy { it.stopSequence }
        } else {
            points
        }
        val firstRawDeparture = ordered.first().departureMin.takeIf { it >= 0 }
            ?: ordered.first().arrivalMin.takeIf { it >= 0 }
            ?: return null

        var previousEventAbsoluteMin: Long? = null
        val timedStops = ordered.map { point ->
            val rawArrival = point.arrivalMin.takeIf { it >= 0 }
                ?: point.departureMin.takeIf { it >= 0 }
            val rawDeparture = point.departureMin.takeIf { it >= 0 }
                ?: point.arrivalMin.takeIf { it >= 0 }

            val arrivalAbsolute = rawArrival?.let {
                liftToNotBefore(it.toLong(), previousEventAbsoluteMin)
            } ?: previousEventAbsoluteMin ?: return null
            val departureAbsolute = rawDeparture?.let {
                liftToNotBefore(it.toLong(), arrivalAbsolute)
            } ?: arrivalAbsolute

            previousEventAbsoluteMin = departureAbsolute
            ElapsedScheduleStop(
                point = point,
                arrivalAbsoluteMin = arrivalAbsolute,
                departureAbsoluteMin = departureAbsolute
            )
        }

        val originDepartureAbsolute = timedStops.first().let { first ->
            // The origin departure is the reference instant; arrival can precede it.
            liftToNotBefore(firstRawDeparture.toLong(), first.arrivalAbsoluteMin)
        }
        val lastArrivalAbsolute = timedStops.last().arrivalAbsoluteMin
        val totalJourneyMinutes = (lastArrivalAbsolute - originDepartureAbsolute).coerceAtLeast(0L)
        val originServiceDay = Math.floorDiv(originDepartureAbsolute, MINUTES_PER_DAY)
        val destinationServiceDay = Math.floorDiv(lastArrivalAbsolute, MINUTES_PER_DAY)
        val journeyDayCount = (destinationServiceDay - originServiceDay + 1L)
            .coerceIn(1L, 366L)
            .toInt()

        return ElapsedSchedule(
            stops = timedStops,
            originDepartureAbsoluteMin = originDepartureAbsolute,
            originDepartureClockMin = Math.floorMod(originDepartureAbsolute, MINUTES_PER_DAY),
            totalJourneyMinutes = totalJourneyMinutes,
            journeyDayCount = journeyDayCount
        )
    }

    private fun liftToNotBefore(value: Long, minimum: Long?): Long {
        if (minimum == null || value >= minimum) return value
        val missing = minimum - value
        val daysToAdd = ceil(missing.toDouble() / MINUTES_PER_DAY.toDouble()).toLong()
        return value + daysToAdd * MINUTES_PER_DAY
    }

    private fun estimateAt(
        stop: ElapsedScheduleStop,
        nextStop: ElapsedScheduleStop?,
        distanceKm: Double,
        progressFraction: Float,
        state: TimetableRunState,
        elapsedMinutes: Long,
        totalMinutes: Long,
        minutesRemaining: Long?,
        segmentFraction: Float
    ) = TimetablePositionEstimate(
        distanceKm = distanceKm,
        stationCode = stop.point.stationCode,
        nextStationCode = nextStop?.point?.stationCode,
        progressFraction = progressFraction.coerceIn(0f, 1f),
        state = state,
        elapsedJourneyMinutes = elapsedMinutes,
        journeyDurationMinutes = totalMinutes,
        minutesRemaining = minutesRemaining,
        segmentFraction = segmentFraction.coerceIn(0f, 1f)
    )

    private fun routeProgress(
        schedule: ElapsedSchedule,
        distanceKm: Double,
        elapsedMinutes: Long
    ): Float {
        val firstDistance = schedule.stops.first().point.distanceKm
        val lastDistance = schedule.stops.last().point.distanceKm
        if (firstDistance.isFinite() && lastDistance.isFinite() && lastDistance > firstDistance) {
            val distanceFraction = (distanceKm - firstDistance) / (lastDistance - firstDistance)
            if (distanceFraction.isFinite()) return distanceFraction.toFloat().coerceIn(0f, 1f)
        }
        return if (schedule.totalJourneyMinutes <= 0L) 0f
        else (elapsedMinutes.toDouble() / schedule.totalJourneyMinutes.toDouble()).toFloat().coerceIn(0f, 1f)
    }
}
