package com.findyourtrain.app.data.timetable

import org.json.JSONObject

data class VerifiedTrainStop(
    val stopSequence: Int,
    val stationCode: String,
    val stationName: String,
    val arrivalMin: Int,
    val departureMin: Int,
    val distanceKm: Double,
    val latitude: Double,
    val longitude: Double
)

data class VerifiedTrainSchedule(
    val trainNo: Int,
    val name: String,
    val type: String,
    val runDays: Int,
    val previousTrainNo: Int?,
    val aliasSourceUrl: String?,
    val effectiveFrom: String?,
    val sourceUrl: String,
    val sourceLicense: String,
    val stops: List<VerifiedTrainStop>
) {
    fun toTrainEntity() = TrainEntity(
        trainNo = trainNo,
        name = name,
        runDays = runDays,
        type = type,
        previousTrainNo = previousTrainNo
    )

    fun toScheduleRows(stationIds: Map<String, Int>) = stops.map { stop ->
        ScheduleStopEntity(
            trainNo = trainNo,
            stationId = requireNotNull(stationIds[stop.stationCode]) {
                "Missing Room station id for ${stop.stationCode}"
            },
            stopSeq = stop.stopSequence,
            arrivalMin = stop.arrivalMin,
            departureMin = stop.departureMin,
            distanceKm = stop.distanceKm,
            platformHint = null
        )
    }

    fun toStationEntities(stationIds: Map<String, Int>) = stops
        .distinctBy { it.stationCode }
        .map { stop ->
            StationEntity(
                id = requireNotNull(stationIds[stop.stationCode]),
                code = stop.stationCode,
                name = stop.stationName,
                lat = stop.latitude,
                lon = stop.longitude
            )
        }
}

/**
 * Parser for the signed enrichment JSON schema. The RSA envelope is checked by the
 * WorkManager worker before these fields are accepted for Room persistence.
 */
object VerifiedTrainScheduleParser {
    private val stationCodePattern = Regex("[A-Z0-9]{2,8}")
    private val acceptedLicenses = setOf("CC0", "MIT", "ODbL")

    fun parseSignedPayload(payload: ByteArray): List<VerifiedTrainSchedule> {
        require(payload.isNotEmpty() && payload.size <= MAX_PAYLOAD_BYTES) {
            "Enrichment payload is empty or exceeds the size limit."
        }
        val root = JSONObject(String(payload, Charsets.UTF_8))
        require(root.optInt("schema_version", 0) == SCHEMA_VERSION) {
            "Unsupported enrichment payload schema."
        }
        val trains = root.getJSONArray("trains")
        require(trains.length() in 1..MAX_TRAINS_PER_RESPONSE) {
            "Enrichment response must include 1..$MAX_TRAINS_PER_RESPONSE trains."
        }
        return (0 until trains.length()).map { index ->
            parseTrain(trains.getJSONObject(index))
        }
    }

    private fun parseTrain(raw: JSONObject): VerifiedTrainSchedule {
        val trainNo = raw.getInt("train_no")
        require(trainNo in 1..99_999) { "Invalid train number." }
        val name = raw.getString("name").trim()
        require(name.isNotEmpty() && name.length <= 160) { "Invalid train name." }
        val type = raw.optString("type", "EXP").trim().ifBlank { "EXP" }
        val runDays = raw.optInt("days_of_run", 0)
        require(runDays in 0..127) { "days_of_run must be a 7-bit MTWTFSS mask." }
        val previousTrainNo = if (raw.isNull("previous_train_no")) null else raw.getInt("previous_train_no")
        if (previousTrainNo != null) {
            require(previousTrainNo in 1..99_999 && previousTrainNo != trainNo) {
                "Invalid previous train-number alias."
            }
        }
        val sourceUrl = raw.getString("source_url").trim()
        require(sourceUrl.startsWith("https://")) { "Enrichment source URL must use HTTPS." }
        val sourceLicense = raw.getString("source_license").trim()
        require(sourceLicense in acceptedLicenses) { "Enrichment source license is not allow-listed." }
        val aliasSourceUrl = if (previousTrainNo == null) null else
            raw.optString("alias_source_url", sourceUrl).trim().also {
                require(it.startsWith("https://")) { "Alias provenance URL must use HTTPS." }
            }
        val effectiveFrom = raw.optString("effective_from").takeIf { it.isNotBlank() }

        val rawStops = raw.getJSONArray("stops")
        require(rawStops.length() in 2..2_000) { "A verified train requires 2..2000 ordered stops." }
        val seenKeys = mutableSetOf<Pair<String, Int>>()
        var previousSequence = 0
        var previousDistance = -1.0
        val stops = (0 until rawStops.length()).map { index ->
            val stop = rawStops.getJSONObject(index)
            val sequence = stop.getInt("stop_seq")
            val code = stop.getString("station_code").trim().uppercase()
            val stationName = stop.getString("station_name").trim()
            val arrival = stop.getInt("arrival_min")
            val departure = stop.getInt("departure_min")
            val distance = stop.getDouble("distance_km")
            val latitude = stop.optDouble("latitude", 0.0)
            val longitude = stop.optDouble("longitude", 0.0)
            require(sequence > previousSequence && sequence <= 10_000) {
                "Stop sequence must be strictly increasing."
            }
            require(stationCodePattern.matches(code)) { "Invalid station code: $code" }
            require(stationName.isNotBlank() && stationName.length <= 160) { "Invalid station name." }
            require(arrival >= 0 && departure >= arrival) { "Invalid arrival/departure minute." }
            require(distance.isFinite() && distance >= previousDistance) { "Distance must not decrease." }
            require(latitude.isFinite() && latitude in -90.0..90.0) { "Invalid station latitude." }
            require(longitude.isFinite() && longitude in -180.0..180.0) { "Invalid station longitude." }
            require(seenKeys.add(code to sequence)) { "Duplicate (train_no, station_code, stop_sequence) stop." }
            previousSequence = sequence
            previousDistance = distance
            VerifiedTrainStop(
                stopSequence = sequence,
                stationCode = code,
                stationName = stationName,
                arrivalMin = arrival,
                departureMin = departure,
                distanceKm = distance,
                latitude = latitude,
                longitude = longitude
            )
        }
        require(stops.last().distanceKm >= stops.first().distanceKm) { "Invalid route distance." }
        return VerifiedTrainSchedule(
            trainNo = trainNo,
            name = name,
            type = type,
            runDays = runDays,
            previousTrainNo = previousTrainNo,
            aliasSourceUrl = aliasSourceUrl,
            effectiveFrom = effectiveFrom,
            sourceUrl = sourceUrl,
            sourceLicense = sourceLicense,
            stops = stops
        )
    }

    const val SCHEMA_VERSION = 1
    const val MAX_PAYLOAD_BYTES = 8 * 1024 * 1024
    const val MAX_TRAINS_PER_RESPONSE = 50
}
