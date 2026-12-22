package com.findyourtrain.app.data.timetable

import kotlin.math.*

data class NearbyStation(
    val station: StationEntity,
    val distanceKm: Double
)

data class StationRoutePoint(
    val stationCode: String,
    val stationName: String,
    val latitude: Double,
    val longitude: Double,
    val distanceKm: Double
)

data class GpsRouteMatch(
    val routeDistanceKm: Double,
    val distanceToRouteKm: Double,
    val nearestStationCode: String
)

/** Pure distance and route projection functions, testable without Android services. */
object HybridLocationMatcher {
    private const val EARTH_RADIUS_KM = 6371.0088

    fun distanceKm(latitude1: Double, longitude1: Double, latitude2: Double, longitude2: Double): Double {
        val lat1 = Math.toRadians(latitude1)
        val lat2 = Math.toRadians(latitude2)
        val deltaLat = Math.toRadians(latitude2 - latitude1)
        val deltaLon = Math.toRadians(longitude2 - longitude1)
        val a = sin(deltaLat / 2).pow(2) +
            cos(lat1) * cos(lat2) * sin(deltaLon / 2).pow(2)
        return 2.0 * EARTH_RADIUS_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun nearestStations(
        latitude: Double,
        longitude: Double,
        stations: List<StationEntity>,
        limit: Int = 5
    ): List<NearbyStation> {
        if (!valid(latitude, longitude) || limit <= 0) return emptyList()
        return stations.asSequence()
            .filter { valid(it.lat, it.lon) }
            .map { NearbyStation(it, distanceKm(latitude, longitude, it.lat, it.lon)) }
            .sortedBy { it.distanceKm }
            .take(limit)
            .toList()
    }

    /** Snap a GPS fix to the closest adjacent real timetable route segment. */
    fun snapToRoute(
        latitude: Double,
        longitude: Double,
        route: List<StationRoutePoint>,
        maxDistanceKm: Double = 8.0
    ): GpsRouteMatch? {
        if (!valid(latitude, longitude) || route.isEmpty()) return null
        val points = route.filter { valid(it.latitude, it.longitude) }
        if (points.isEmpty()) return null
        if (points.size == 1) {
            val only = points.first()
            val distance = distanceKm(latitude, longitude, only.latitude, only.longitude)
            return if (distance <= maxDistanceKm) GpsRouteMatch(only.distanceKm, distance, only.stationCode) else null
        }

        val kmPerDegreeLon = 111.320 * cos(Math.toRadians(latitude)).coerceAtLeast(0.01)
        val kmPerDegreeLat = 110.574
        var best: GpsRouteMatch? = null
        for (index in 0 until points.lastIndex) {
            val from = points[index]
            val to = points[index + 1]
            val ax = (from.longitude - longitude) * kmPerDegreeLon
            val ay = (from.latitude - latitude) * kmPerDegreeLat
            val bx = (to.longitude - longitude) * kmPerDegreeLon
            val by = (to.latitude - latitude) * kmPerDegreeLat
            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            val fraction = if (lengthSquared <= 1e-9) 0.0 else {
                (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
            }
            val distance = hypot(ax + fraction * dx, ay + fraction * dy)
            if (best == null || distance < best.distanceToRouteKm) {
                best = GpsRouteMatch(
                    routeDistanceKm = from.distanceKm + (to.distanceKm - from.distanceKm) * fraction,
                    distanceToRouteKm = distance,
                    nearestStationCode = if (fraction < 0.5) from.stationCode else to.stationCode
                )
            }
        }
        return best?.takeIf { it.distanceToRouteKm <= maxDistanceKm }
    }

    private fun valid(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            !(latitude == 0.0 && longitude == 0.0)
}
