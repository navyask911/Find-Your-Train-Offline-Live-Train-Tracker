package com.findyourtrain.app.data.user

/**
 * Device-local queue for train numbers missing from the bundled timetable.
 * This store never performs network I/O. Enrichment is a separate, opt-in WorkManager path.
 */
class MissingTrainQueueStore(private val dao: UserDataDao) {
    suspend fun enqueueManualTrain(
        trainNo: Int,
        recordedAtMs: Long,
        originStationCode: String? = null
    ) {
        val normalizedOrigin = normalizeStationCode(originStationCode)
        require(trainNo in 1..99_999) { "trainNo must be between 1 and 99999" }
        require(recordedAtMs > 0L) { "recordedAtMs must be positive" }

        val previous = dao.getMissingTrain(trainNo)
        dao.upsertMissingTrain(
            MissingTrainQueueEntity(
                trainNo = trainNo,
                originStationCode = normalizedOrigin ?: previous?.originStationCode,
                nearbyStationCode = previous?.nearbyStationCode,
                source = "USER_ENTRY",
                status = "PENDING_ENRICHMENT",
                recordedAtMs = previous?.recordedAtMs ?: recordedAtMs,
                updatedAtMs = recordedAtMs
            )
        )
    }

    suspend fun recordNearbyStation(trainNo: Int, stationCode: String, recordedAtMs: Long) {
        val normalized = normalizeStationCode(stationCode) ?: return
        if (trainNo !in 1..99_999 || recordedAtMs <= 0L) return
        dao.updateMissingTrainNearbyStation(trainNo, normalized, recordedAtMs)
    }

    companion object {
        fun createEntry(
            trainNo: Int,
            recordedAtMs: Long,
            originStationCode: String? = null
        ): MissingTrainQueueEntity {
            require(trainNo in 1..99_999) { "trainNo must be between 1 and 99999" }
            require(recordedAtMs > 0L) { "recordedAtMs must be positive" }
            return MissingTrainQueueEntity(
                trainNo = trainNo,
                originStationCode = normalizeStationCode(originStationCode),
                nearbyStationCode = null,
                source = "USER_ENTRY",
                status = "PENDING_ENRICHMENT",
                recordedAtMs = recordedAtMs,
                updatedAtMs = recordedAtMs
            )
        }

        private fun normalizeStationCode(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val value = raw.trim().uppercase()
            require(value.matches(Regex("[A-Z0-9]{2,8}"))) { "invalid station code" }
            return value
        }
    }
}
