package com.findyourtrain.app.data.transit

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream

enum class OfflineTransitDatabaseState {
    MISSING_ASSET,
    SCHEMA_ONLY,
    EMPTY,
    READY,
    UNREADABLE
}

data class OfflineTransitRoute(
    val id: String,
    val name: String,
    val origin: String?,
    val destination: String?,
    val operator: String?,
    val serviceType: String?,
    val detail: String?
)

data class OfflineTransitDatabaseSnapshot(
    val state: OfflineTransitDatabaseState,
    val routes: List<OfflineTransitRoute> = emptyList(),
    val routeTable: String? = null
) {
    val hasRoutes: Boolean get() = state == OfflineTransitDatabaseState.READY && routes.isNotEmpty()

    companion object {
        internal fun classify(
            assetAvailable: Boolean,
            userTables: Set<String>,
            routeTable: String?,
            routeRowCount: Int
        ): OfflineTransitDatabaseState = when {
            !assetAvailable -> OfflineTransitDatabaseState.MISSING_ASSET
            routeTable == null -> OfflineTransitDatabaseState.SCHEMA_ONLY
            routeRowCount <= 0 -> OfflineTransitDatabaseState.EMPTY
            else -> OfflineTransitDatabaseState.READY
        }
    }
}

/**
 * Read-only adapter for the independent metro_india.db and bus_india.db assets.
 *
 * Each asset is copied byte-for-byte to the app cache before opening with
 * SQLiteDatabase.OPEN_READONLY. No railway timetable/tower database is opened,
 * migrated, or modified by this adapter.
 */
class OfflineTransitDatabaseDao(
    private val context: Context,
    private val assetName: String
) {
    fun loadRoutes(limit: Int = DEFAULT_LIMIT): OfflineTransitDatabaseSnapshot {
        val cacheFile = copyBundledAssetToCache() ?: return OfflineTransitDatabaseSnapshot(
            state = OfflineTransitDatabaseState.MISSING_ASSET
        )
        var database: SQLiteDatabase? = null
        return try {
            database = SQLiteDatabase.openDatabase(
                cacheFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            val tables = readUserTables(database)
            val routeTable = chooseRouteTable(tables)
            if (routeTable == null) {
                OfflineTransitDatabaseSnapshot(
                    state = OfflineTransitDatabaseSnapshot.classify(
                        assetAvailable = true,
                        userTables = tables,
                        routeTable = null,
                        routeRowCount = 0
                    )
                )
            } else {
                val rows = if (
                    assetName.equals(BUS_DATABASE, ignoreCase = true) &&
                    routeTable.equals("bus_routes", ignoreCase = true)
                ) {
                    readBusRoutes(database, routeTable, limit.coerceIn(1, MAX_LIMIT))
                } else {
                    readGenericRoutes(database, routeTable, limit.coerceIn(1, MAX_LIMIT))
                }
                OfflineTransitDatabaseSnapshot(
                    state = OfflineTransitDatabaseSnapshot.classify(
                        assetAvailable = true,
                        userTables = tables,
                        routeTable = routeTable,
                        routeRowCount = rows.size
                    ),
                    routes = rows,
                    routeTable = routeTable
                )
            }
        } catch (_: Exception) {
            OfflineTransitDatabaseSnapshot(state = OfflineTransitDatabaseState.UNREADABLE)
        } finally {
            runCatching { database?.close() }
        }
    }

    private fun copyBundledAssetToCache(): File? {
        val safeName = assetName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9_.-]"), "_")
        val target = File(context.cacheDir, "readonly_$safeName")
        return try {
            context.assets.open(assetName).use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            }
            target.takeIf { it.isFile && it.length() > 0L }
        } catch (_: FileNotFoundException) {
            target.delete()
            null
        } catch (_: Exception) {
            target.delete()
            null
        }
    }

    private fun readUserTables(database: SQLiteDatabase): Set<String> {
        val names = linkedSetOf<String>()
        database.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.getString(0)?.takeIf(String::isNotBlank)?.let(names::add)
            }
        }
        return names
    }

    private fun chooseRouteTable(tables: Set<String>): String? {
        val preferred = if (assetName.equals(BUS_DATABASE, ignoreCase = true)) {
            listOf("bus_routes", "routes", "route")
        } else {
            listOf("metro_routes", "routes", "metro_lines", "lines", "route")
        }
        return preferred.firstOrNull { candidate -> tables.any { it.equals(candidate, true) } }
            ?: tables.firstOrNull { name ->
                name.contains("route", ignoreCase = true) ||
                    name.contains("line", ignoreCase = true)
            }
    }

    private fun readBusRoutes(
        database: SQLiteDatabase,
        routeTable: String,
        limit: Int
    ): List<OfflineTransitRoute> {
        val routeColumns = readColumns(database, routeTable)
        if (!routeColumns.containsAll(setOf("route_id", "route_name"))) {
            return readGenericRoutes(database, routeTable, limit)
        }
        val tables = readUserTables(database)
        val hasStops = tables.any { it.equals("bus_stops", true) } &&
            readColumns(database, "bus_stops").containsAll(setOf("stop_id", "stop_name", "city"))
        val hasOperators = tables.any { it.equals("bus_operators", true) } &&
            readColumns(database, "bus_operators").containsAll(setOf("operator_id", "operator_name"))

        val originExpression = if (hasStops && routeColumns.contains("origin_stop_id")) {
            "COALESCE(origin.stop_name, '') || CASE WHEN origin.city IS NOT NULL AND origin.city != '' THEN ', ' || origin.city ELSE '' END"
        } else if (routeColumns.contains("origin_stop_id")) {
            "CAST(r.origin_stop_id AS TEXT)"
        } else {
            "''"
        }
        val destinationExpression = if (hasStops && routeColumns.contains("destination_stop_id")) {
            "COALESCE(destination.stop_name, '') || CASE WHEN destination.city IS NOT NULL AND destination.city != '' THEN ', ' || destination.city ELSE '' END"
        } else if (routeColumns.contains("destination_stop_id")) {
            "CAST(r.destination_stop_id AS TEXT)"
        } else {
            "''"
        }
        val operatorExpression = if (hasOperators && routeColumns.contains("operator_id")) {
            "COALESCE(operator.operator_name, '')"
        } else {
            "''"
        }
        val joins = buildString {
            if (hasStops && routeColumns.contains("origin_stop_id")) {
                append(" LEFT JOIN bus_stops origin ON origin.stop_id = r.origin_stop_id")
            }
            if (hasStops && routeColumns.contains("destination_stop_id")) {
                append(" LEFT JOIN bus_stops destination ON destination.stop_id = r.destination_stop_id")
            }
            if (hasOperators && routeColumns.contains("operator_id")) {
                append(" LEFT JOIN bus_operators operator ON operator.operator_id = r.operator_id")
            }
        }
        val activeFilter = if (routeColumns.contains("is_active")) "WHERE COALESCE(r.is_active, 1) = 1" else ""
        val serviceTypeExpression = if (routeColumns.contains("bus_type")) "r.bus_type" else "''"
        val detailExpression = if (routeColumns.contains("distance_km")) {
            "CAST(r.distance_km AS TEXT) || ' km'"
        } else {
            "''"
        }
        val sql = """
            SELECT
                CAST(r.route_id AS TEXT) AS route_id,
                r.route_name AS route_name,
                $originExpression AS origin_name,
                $destinationExpression AS destination_name,
                $operatorExpression AS operator_name,
                $serviceTypeExpression AS service_type,
                $detailExpression AS detail
            FROM bus_routes r
            $joins
            $activeFilter
            ORDER BY r.route_name COLLATE NOCASE
            LIMIT ?
        """.trimIndent()
        return database.rawQuery(sql, arrayOf(limit.toString())).use { cursor ->
            cursor.toTransitRoutes()
        }
    }

    private fun readGenericRoutes(
        database: SQLiteDatabase,
        table: String,
        limit: Int
    ): List<OfflineTransitRoute> {
        val columns = readColumns(database, table)
        val nameColumn = findColumn(
            columns,
            "route_name", "line_name", "service_name", "name", "route", "line"
        ) ?: return emptyList()
        val originColumn = findColumn(
            columns,
            "origin", "origin_name", "origin_station", "origin_station_name",
            "from_station", "from_station_name", "source_station", "start_station",
            "from_station_id", "origin_station_id", "origin_stop_id", "from"
        )
        val destinationColumn = findColumn(
            columns,
            "destination", "destination_name", "destination_station", "destination_station_name",
            "to_station", "to_station_name", "target_station", "end_station",
            "to_station_id", "destination_station_id", "destination_stop_id", "to"
        )
        val idColumn = findColumn(columns, "route_id", "line_id", "id")
        val operatorColumn = findColumn(columns, "operator_name", "agency_name", "operator", "agency")
        val typeColumn = findColumn(columns, "service_type", "mode", "vehicle_type", "line_type")
        val detailColumn = findColumn(columns, "distance_km", "distance", "frequency", "headway")

        val projection = listOf(
            idColumn?.let { "${quote(it)} AS route_id" } ?: "rowid AS route_id",
            "${quote(nameColumn)} AS route_name",
            originColumn?.let { "${quote(it)} AS origin_name" } ?: "'' AS origin_name",
            destinationColumn?.let { "${quote(it)} AS destination_name" } ?: "'' AS destination_name",
            operatorColumn?.let { "${quote(it)} AS operator_name" } ?: "'' AS operator_name",
            typeColumn?.let { "${quote(it)} AS service_type" } ?: "'' AS service_type",
            detailColumn?.let { "${quote(it)} AS detail" } ?: "'' AS detail"
        ).joinToString(", ")
        val sql = "SELECT $projection FROM ${quote(table)} ORDER BY ${quote(nameColumn)} COLLATE NOCASE LIMIT ?"
        return database.rawQuery(sql, arrayOf(limit.toString())).use { cursor ->
            val rows = cursor.toTransitRoutes()
            rows.map { row ->
                row.copy(
                    origin = resolveStationReference(database, originColumn, row.origin),
                    destination = resolveStationReference(database, destinationColumn, row.destination)
                )
            }
        }
    }

    private fun resolveStationReference(
        database: SQLiteDatabase,
        routeField: String?,
        value: String?
    ): String? {
        val normalizedField = routeField?.lowercase() ?: return value
        if (value.isNullOrBlank()) return value
        val looksLikeId = normalizedField.endsWith("_id") || normalizedField.endsWith("id")
        if (!looksLikeId) return value
        val targetTables = readUserTables(database).filter {
            it.contains("station", true) || it.contains("stop", true)
        }
        for (table in targetTables) {
            val columns = readColumns(database, table)
            val id = findColumn(columns, "station_id", "stop_id", "id") ?: continue
            val name = findColumn(columns, "station_name", "stop_name", "name", "code") ?: continue
            val sql = "SELECT ${quote(name)} FROM ${quote(table)} WHERE ${quote(id)} = ? LIMIT 1"
            database.rawQuery(sql, arrayOf(value)).use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)?.takeIf(String::isNotBlank) ?: value
            }
        }
        return value
    }

    private fun readColumns(database: SQLiteDatabase, table: String): Set<String> {
        val columns = linkedSetOf<String>()
        database.rawQuery("PRAGMA table_info(${quote(table)})", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIndex >= 0) cursor.getString(nameIndex)?.lowercase()?.let(columns::add)
            }
        }
        return columns
    }

    private fun Cursor.toTransitRoutes(): List<OfflineTransitRoute> {
        val output = mutableListOf<OfflineTransitRoute>()
        while (moveToNext()) {
            val id = getString(getColumnIndexOrThrow("route_id")).orEmpty()
            val name = getString(getColumnIndexOrThrow("route_name")).orEmpty().trim()
            if (name.isBlank()) continue
            output += OfflineTransitRoute(
                id = id.ifBlank { name },
                name = name,
                origin = getString(getColumnIndexOrThrow("origin_name"))?.takeIf(String::isNotBlank),
                destination = getString(getColumnIndexOrThrow("destination_name"))?.takeIf(String::isNotBlank),
                operator = getString(getColumnIndexOrThrow("operator_name"))?.takeIf(String::isNotBlank),
                serviceType = getString(getColumnIndexOrThrow("service_type"))?.takeIf(String::isNotBlank),
                detail = getString(getColumnIndexOrThrow("detail"))?.takeIf(String::isNotBlank)
            )
        }
        return output
    }

    private fun findColumn(columns: Set<String>, vararg candidates: String): String? =
        candidates.firstOrNull { candidate -> columns.contains(candidate.lowercase()) }

    private fun quote(identifier: String): String =
        "\"" + identifier.replace("\"", "\"\"") + "\""

    companion object {
        const val METRO_DATABASE = "metro_india.db"
        const val BUS_DATABASE = "bus_india.db"
        private const val DEFAULT_LIMIT = 100
        private const val MAX_LIMIT = 500
    }
}
