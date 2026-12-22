package com.findyourtrain.app.data.timetable

import kotlinx.coroutines.CancellationException
import java.util.Locale

/**
 * Offline station search and coordinate lookup over the bundled Room database.
 * Current DataMeet rows store code/name/lat/lon (not a city column), so city
 * spelling variants are expanded into station-name/code searches.
 */
class StationRepository(private val dao: TimetableDao) {
    suspend fun searchStations(query: String, limit: Int = 8): List<StationEntity> {
        val variants = StationSearchTerms.queryVariants(query)
        if (variants.isEmpty()) return emptyList()
        val found = linkedMapOf<String, StationEntity>()
        variants.forEach { variant ->
            val ftsQuery = StationSearchTerms.fts5PrefixQuery(variant)
            if (ftsQuery.isNotBlank()) {
                val ftsRows = try {
                    dao.searchStationsFts(ftsQuery, limit * 2)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                ftsRows.forEach { found.putIfAbsent(it.code.uppercase(Locale.ROOT), it) }
            }
            val fallbackRows = try {
                dao.searchStationsFallback(variant, limit * 2)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            fallbackRows.forEach { found.putIfAbsent(it.code.uppercase(Locale.ROOT), it) }
        }

        val original = query.trim()
        return found.values
            .sortedWith(
                compareBy<StationEntity> {
                    when {
                        it.code.equals(original, ignoreCase = true) -> 0
                        it.code.startsWith(original, ignoreCase = true) -> 1
                        it.name.startsWith(original, ignoreCase = true) -> 2
                        else -> 3
                    }
                }.thenBy { it.name.lowercase(Locale.ROOT) }
            )
            .take(limit)
    }

    suspend fun findStation(query: String): StationEntity? =
        searchStations(query, limit = 1).firstOrNull()

    suspend fun nearestStations(
        latitude: Double,
        longitude: Double,
        limit: Int = 5
    ): List<NearbyStation> {
        val stations = try {
            dao.getAllStations()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        return HybridLocationMatcher.nearestStations(
            latitude = latitude,
            longitude = longitude,
            stations = stations,
            limit = limit
        )
    }
}

object StationSearchTerms {
    private val aliases = listOf(
        listOf("TUMKUR", "TUMAKURU", "TK"),
        listOf("BANGALORE", "BENGALURU"),
        listOf("MYSORE", "MYSURU")
    )

    fun queryVariants(query: String): List<String> {
        val normalized = query.trim()
        if (normalized.codePointCount(0, normalized.length) < 2) return emptyList()
        val upper = normalized.uppercase(Locale.ROOT)
        val aliasGroup = aliases.firstOrNull { group ->
            group.any { alias -> alias.startsWith(upper) || upper.startsWith(alias) }
        }
        return (listOf(normalized) + aliasGroup.orEmpty()).distinct()
    }

    /** Adds familiar metropolitan/legacy names without changing the stored station record. */
    fun displayName(name: String): String {
        val upper = name.uppercase(Locale.ROOT)
        val aliased = when {
            "BENGALURU" in upper || "BANGALORE" in upper ->
                name.replace(Regex("(?i)BENGALURU|BANGALORE"), "Bengaluru") + " (Bangalore)"
            "TUMAKURU" in upper || "TUMKUR" in upper ->
                name.replace(Regex("(?i)TUMAKURU|TUMKUR"), "Tumakuru") + " (Tumkur)"
            "MYSURU" in upper || "MYSORE" in upper ->
                name.replace(Regex("(?i)MYSURU|MYSORE"), "Mysuru") + " (Mysore)"
            else -> name
        }
        return aliased
            .replace(Regex("(?i)\\bCANTT\\b"), "Cantt.")
            .replace(Regex("(?i)\\bJN\\b"), "Jn")
    }

    /** Safe FTS5 token-prefix query, for example "TUM" -> "tum*". */
    fun fts5PrefixQuery(query: String): String =
        query.trim()
            .split(Regex("\\s+"))
            .map { token ->
                token.replace(Regex("[^\\p{L}\\p{N}]"), "")
                    .lowercase(Locale.ROOT)
            }
            .filter { it.isNotBlank() }
            .joinToString(" AND ") { token -> "$token*" }
}
