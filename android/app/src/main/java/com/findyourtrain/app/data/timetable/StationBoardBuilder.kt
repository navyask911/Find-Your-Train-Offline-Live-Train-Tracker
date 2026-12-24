package com.findyourtrain.app.data.timetable

import androidx.room.ColumnInfo
import java.time.LocalTime

/**
 * Station departure row read from the bundled timetable and local platform cache.
 * This is a query projection, not a Room entity and does not change any schema.
 */
data class StationDepartureCandidate(
    @ColumnInfo(name = "train_no") val trainNo: Int,
    @ColumnInfo(name = "train_name") val trainName: String,
    @ColumnInfo(name = "train_type") val trainType: String?,
    @ColumnInfo(name = "stop_seq") val stopSeq: Int,
    @ColumnInfo(name = "station_code") val stationCode: String,
    @ColumnInfo(name = "station_name") val stationName: String,
    @ColumnInfo(name = "arrival_min") val arrivalMin: Int,
    @ColumnInfo(name = "departure_min") val departureMin: Int,
    @ColumnInfo(name = "platform_hint") val platformHint: String?,
    @ColumnInfo(name = "platform_no") val platformNo: String?
)

data class StationBoardRow(
    val trainNo: Int,
    val trainName: String,
    val trainType: String?,
    val stopSeq: Int,
    val stationCode: String,
    val stationName: String,
    val arrivalMin: Int,
    val departureMin: Int,
    val departureTime: LocalTime,
    val minutesUntilDeparture: Int,
    val platformHint: String?,
    val platformNo: String?
)

/**
 * Pure-Kotlin filtering and ordering for an offline station departure board.
 * Schedule times may be represented beyond 24:00 for overnight journeys.
 * Matching is done against the local clock's time-of-day, so departures after
 * midnight wrap into the same upcoming window without changing source rows.
 */
object StationBoardBuilder {
    const val DEFAULT_WINDOW_MINUTES = 6 * 60
    const val DEFAULT_MAX_ROWS = 20
    private const val MINUTES_PER_DAY = 24 * 60

    fun build(
        departures: List<StationDepartureCandidate>,
        now: LocalTime,
        windowMinutes: Int = DEFAULT_WINDOW_MINUTES,
        maxRows: Int = DEFAULT_MAX_ROWS
    ): List<StationBoardRow> {
        require(windowMinutes in 1..MINUTES_PER_DAY) {
            "windowMinutes must be between 1 and 1440"
        }
        require(maxRows >= 1) { "maxRows must be positive" }
        if (departures.isEmpty()) return emptyList()

        val currentMinute = now.hour * 60 + now.minute
        return departures.mapNotNull { departure ->
            if (departure.departureMin < 0 || departure.trainNo <= 0) {
                return@mapNotNull null
            }
            val minuteOfDay = Math.floorMod(departure.departureMin, MINUTES_PER_DAY)
            val minutesUntil = Math.floorMod(
                minuteOfDay - currentMinute,
                MINUTES_PER_DAY
            )
            if (minutesUntil > windowMinutes) return@mapNotNull null

            StationBoardRow(
                trainNo = departure.trainNo,
                trainName = departure.trainName,
                trainType = departure.trainType,
                stopSeq = departure.stopSeq,
                stationCode = departure.stationCode,
                stationName = departure.stationName,
                arrivalMin = departure.arrivalMin,
                departureMin = departure.departureMin,
                departureTime = LocalTime.of(
                    minuteOfDay / 60,
                    minuteOfDay % 60
                ),
                minutesUntilDeparture = minutesUntil,
                platformHint = departure.platformHint,
                platformNo = departure.platformNo
            )
        }.sortedWith(
            compareBy<StationBoardRow> { it.minutesUntilDeparture }
                .thenBy { it.trainNo }
                .thenBy { it.stopSeq }
        ).take(maxRows)
    }
}
