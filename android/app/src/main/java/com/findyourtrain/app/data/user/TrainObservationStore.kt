package com.findyourtrain.app.data.user

/**
 * Local-only observation ingestion. This class has no network dependency and writes only
 * to user_data.db, which is never replaced by timetable database OTA updates.
 */
enum class TrainObservationSource {
    USER_ENTRY,
    GPS_MATCH,
    CELL_ID
}

class TrainObservationStore(
    private val dao: UserDataDao
) {
    suspend fun record(
        trainNo: Int,
        stationCode: String,
        stopSequence: Int,
        observedArrivalMs: Long?,
        observedDepartureMs: Long?,
        arrivalDelayMinutes: Int? = null,
        departureDelayMinutes: Int? = null,
        source: TrainObservationSource,
        confidenceScore: Double,
        recordedAtMs: Long,
        daysOfRun: Int
    ) {
        val observation = create(
            trainNo = trainNo,
            stationCode = stationCode,
            stopSequence = stopSequence,
            observedArrivalMs = observedArrivalMs,
            observedDepartureMs = observedDepartureMs,
            arrivalDelayMinutes = arrivalDelayMinutes,
            departureDelayMinutes = departureDelayMinutes,
            source = source,
            confidenceScore = confidenceScore,
            recordedAtMs = recordedAtMs,
            daysOfRun = daysOfRun
        )
        dao.upsertTrainObservation(observation)
    }

    suspend fun forDay(trainNo: Int, mondayZeroBasedIndex: Int): List<TrainObservationEntity> {
        require(trainNo > 0) { "trainNo must be positive" }
        require(mondayZeroBasedIndex in 0..6) { "day index must be Mon=0 through Sun=6" }
        return dao.getTrainObservationsForDay(trainNo, 1 shl mondayZeroBasedIndex)
    }

    companion object {
        fun delayMinutes(observedAtMs: Long?, scheduledMinute: Int?): Int? {
            if (observedAtMs == null || scheduledMinute == null || scheduledMinute < 0) return null
            val actual = java.time.Instant.ofEpochMilli(observedAtMs)
                .atZone(java.time.ZoneId.of("Asia/Kolkata"))
            val actualMinute = actual.hour * 60 + actual.minute
            val expectedMinute = scheduledMinute % 1440
            return ((actualMinute - expectedMinute + 720 + 1440) % 1440) - 720
        }

        fun create(
            trainNo: Int,
            stationCode: String,
            stopSequence: Int,
            observedArrivalMs: Long?,
            observedDepartureMs: Long?,
            arrivalDelayMinutes: Int? = null,
            departureDelayMinutes: Int? = null,
            source: TrainObservationSource,
            confidenceScore: Double,
            recordedAtMs: Long,
            daysOfRun: Int
        ): TrainObservationEntity {
            val normalizedCode = stationCode.trim().uppercase()
            require(trainNo > 0) { "trainNo must be positive" }
            require(normalizedCode.matches(Regex("[A-Z0-9]{2,8}"))) { "invalid station code" }
            require(stopSequence in 1..10_000) { "stopSequence must be between 1 and 10000" }
            require(observedArrivalMs != null || observedDepartureMs != null) {
                "at least one observed time is required"
            }
            require((observedArrivalMs ?: 0L) >= 0L && (observedDepartureMs ?: 0L) >= 0L) {
                "observation timestamps cannot be negative"
            }
            require(confidenceScore.isFinite() && confidenceScore in 0.0..1.0) {
                "confidenceScore must be between 0 and 1"
            }
            require(recordedAtMs > 0L) { "recordedAtMs must be positive" }
            require(daysOfRun in 0..127) { "daysOfRun must be a 7-bit MTWTFSS mask" }

            return TrainObservationEntity(
                trainNo = trainNo,
                stationCode = normalizedCode,
                stopSequence = stopSequence,
                observedArrivalMs = observedArrivalMs,
                observedDepartureMs = observedDepartureMs,
                arrivalDelayMinutes = arrivalDelayMinutes,
                departureDelayMinutes = departureDelayMinutes,
                source = source.name,
                confidenceScore = confidenceScore,
                recordedAtMs = recordedAtMs,
                daysOfRun = daysOfRun
            )
        }
    }
}
