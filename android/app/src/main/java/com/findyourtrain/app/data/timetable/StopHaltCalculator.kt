package com.findyourtrain.app.data.timetable

/**
 * Classification for a station stop's scheduled dwell/position.
 */
enum class StopHaltType {
    ORIGIN,
    TERMINUS,
    PASS_THROUGH,
    HALT
}

data class StopHaltResult(
    val type: StopHaltType,
    val durationMinutes: Int? = null
)

/**
 * Pure Kotlin halt-duration calculator.
 *
 * Times accept HH:mm and the timetable's day-offset representation HH:mm +Nd.
 * When no explicit day offset is supplied and departure is earlier than arrival,
 * the departure is treated as occurring after midnight on the following day.
 * Invalid or missing times are intentionally returned as null.
 */
object StopHaltCalculator {
    private const val MINUTES_PER_DAY = 24L * 60L
    private val TIME_PATTERN = Regex("""^([01]\d|2[0-3]):([0-5]\d)(?: \+(\d{1,4})d)?$""")

    fun calculate(
        arrivalTime: String?,
        departureTime: String?,
        isOrigin: Boolean = false,
        isTerminus: Boolean = false
    ): StopHaltResult? {
        val arrival = parseMinutes(arrivalTime) ?: return null
        val departure = parseMinutes(departureTime) ?: return null

        if (isOrigin) return StopHaltResult(StopHaltType.ORIGIN)
        if (isTerminus) return StopHaltResult(StopHaltType.TERMINUS)

        val duration = Math.floorMod(departure.totalMinutes - arrival.totalMinutes, MINUTES_PER_DAY)
        if (duration == 0L) {
            return StopHaltResult(StopHaltType.PASS_THROUGH, durationMinutes = 0)
        }

        return StopHaltResult(
            type = StopHaltType.HALT,
            durationMinutes = duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        )
    }

    private fun parseMinutes(value: String?): ParsedTime? {
        val normalized = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = TIME_PATTERN.matchEntire(normalized) ?: return null
        val hour = match.groupValues[1].toLongOrNull() ?: return null
        val minute = match.groupValues[2].toLongOrNull() ?: return null
        val dayOffset = match.groupValues[3].takeIf { it.isNotEmpty() }?.toLongOrNull() ?: 0L
        if (dayOffset > 10_000L) return null

        return ParsedTime(
            totalMinutes = (dayOffset * MINUTES_PER_DAY) + (hour * 60L) + minute
        )
    }

    private data class ParsedTime(val totalMinutes: Long)
}
