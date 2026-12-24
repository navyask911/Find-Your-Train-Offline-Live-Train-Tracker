package com.findyourtrain.app.data.timetable

import org.json.JSONObject
import java.io.File

/**
 * Read-only local timetable overrides.
 *
 * The optional file is stored in the app-private files directory as [FILE_NAME].
 * Its UTF-8 JSON contract uses schema_version, patch_version, source, and patches.
 * A patch is keyed by train_no + stop_seq + station_code and may supply
 * arrival_min, departure_min, and/or platform_hint.
 *
 * This loader never writes the overlay, the bundled timetable database, or
 * user_data.db. An absent, corrupt, or unsupported file produces an empty
 * overlay so the bundled timetable remains the fallback.
 */
class TimetablePatchOverlay private constructor(
    val patchVersion: String?,
    val source: String?,
    private val patches: Map<PatchKey, StopPatch>
) {
    val isEmpty: Boolean
        get() = patches.isEmpty()

    fun applyTo(
        trainNo: Int,
        bundledStops: List<StopWithStationRow>
    ): List<StopWithStationRow> {
        if (trainNo <= 0 || patches.isEmpty() || bundledStops.isEmpty()) {
            return bundledStops
        }

        return bundledStops.map { stop ->
            val patch = patches[PatchKey(trainNo, stop.stopSeq, stop.stationCode.uppercase())]
                ?: return@map stop
            stop.copy(
                arrivalMin = patch.arrivalMin ?: stop.arrivalMin,
                departureMin = patch.departureMin ?: stop.departureMin,
                platformHint = patch.platformHint ?: stop.platformHint
            )
        }
    }

    fun applyToStationDeparture(
        departure: StationDepartureCandidate
    ): StationDepartureCandidate {
        val patch = patches[
            PatchKey(
                departure.trainNo,
                departure.stopSeq,
                departure.stationCode.uppercase()
            )
        ] ?: return departure
        return departure.copy(
            arrivalMin = patch.arrivalMin ?: departure.arrivalMin,
            departureMin = patch.departureMin ?: departure.departureMin,
            platformHint = patch.platformHint ?: departure.platformHint
        )
    }

    private data class PatchKey(
        val trainNo: Int,
        val stopSeq: Int,
        val stationCode: String
    )

    private data class StopPatch(
        val arrivalMin: Int?,
        val departureMin: Int?,
        val platformHint: String?
    )

    companion object {
        const val FILE_NAME = "timetable_patches.json"
        const val SCHEMA_VERSION = 1
        private const val MAX_FILE_BYTES = 8L * 1024L * 1024L
        private const val MAX_PATCHES = 250_000
        private const val MAX_PLATFORM_HINT_LENGTH = 24

        private val EMPTY = TimetablePatchOverlay(
            patchVersion = null,
            source = null,
            patches = emptyMap()
        )

        /**
         * Opens only the optional app-private JSON file for reading.
         * All failures are intentionally fail-closed to the bundled timetable.
         */
        fun load(file: File): TimetablePatchOverlay {
            return try {
                if (!file.isFile || file.length() !in 1L..MAX_FILE_BYTES) {
                    return EMPTY
                }
                parse(file.readText(Charsets.UTF_8)) ?: EMPTY
            } catch (_: Exception) {
                EMPTY
            }
        }

        private fun parse(payload: String): TimetablePatchOverlay? {
            val root = JSONObject(payload)
            if (requiredInt(root, "schema_version", SCHEMA_VERSION, SCHEMA_VERSION) != SCHEMA_VERSION) {
                return null
            }

            val version = requiredString(root, "patch_version", 64)
            if (!version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}"))) return null
            val source = requiredString(root, "source", 100)
            val rows = root.optJSONArray("patches") ?: return null
            if (rows.length() > MAX_PATCHES) return null

            val parsed = linkedMapOf<PatchKey, StopPatch>()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: return null
                val trainNo = requiredInt(row, "train_no", 1, Int.MAX_VALUE)
                val stopSeq = requiredInt(row, "stop_seq", 1, 10_000)
                val stationCode = requiredString(row, "station_code", 8).uppercase()
                if (!stationCode.matches(Regex("[A-Z0-9]{2,8}"))) return null

                val arrival = optionalInt(row, "arrival_min", 0, 2_879)
                val departure = optionalInt(row, "departure_min", 0, 2_879)
                val platformHint = optionalString(row, "platform_hint", MAX_PLATFORM_HINT_LENGTH)
                if (arrival == null && departure == null && platformHint == null) return null

                val key = PatchKey(trainNo, stopSeq, stationCode)
                if (parsed.containsKey(key)) return null
                parsed[key] = StopPatch(arrival, departure, platformHint)
            }

            return TimetablePatchOverlay(version, source, parsed)
        }

        private fun requiredString(
            json: JSONObject,
            key: String,
            maxLength: Int
        ): String {
            val value = json.get(key) as? String
                ?: throw IllegalArgumentException("$key must be a string")
            val normalized = value.trim()
            require(normalized.isNotEmpty() && normalized.length <= maxLength) {
                "$key is blank or too long"
            }
            return normalized
        }

        private fun requiredInt(
            json: JSONObject,
            key: String,
            minimum: Int,
            maximum: Int
        ): Int {
            val raw = json.get(key)
            require(raw is Number) { "$key must be numeric" }
            val number = raw.toDouble()
            require(number.isFinite() && number % 1.0 == 0.0) {
                "$key must be an integer"
            }
            val value = number.toLong()
            require(value in minimum.toLong()..maximum.toLong()) {
                "$key is out of range"
            }
            return value.toInt()
        }

        private fun optionalInt(
            json: JSONObject,
            key: String,
            minimum: Int,
            maximum: Int
        ): Int? {
            if (!json.has(key) || json.isNull(key)) return null
            return requiredInt(json, key, minimum, maximum)
        }

        private fun optionalString(
            json: JSONObject,
            key: String,
            maxLength: Int
        ): String? {
            if (!json.has(key) || json.isNull(key)) return null
            val value = json.get(key) as? String
                ?: throw IllegalArgumentException("$key must be a string")
            val normalized = value.trim()
            require(normalized.isNotEmpty() && normalized.length <= maxLength) {
                "$key is blank or too long"
            }
            return normalized
        }
    }
}
