package com.findyourtrain.app.core.tracking

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A single adjacent-point edge from a real railway polyline.
 *
 * [id] must identify this edge, not merely the containing way, so a snap is
 * traceable to the exact part of the source geometry.
 */
data class RailSegment(
    val id: Long,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double
)

/** Nearest point on a railway edge, with its perpendicular offset from the fix. */
data class SnapResult(
    val latitude: Double,
    val longitude: Double,
    val segmentId: Long,
    val distanceMeters: Double
)

/**
 * Android-free nearest-edge map matcher for bundled India railway linework.
 *
 * The caller supplies actual OSM/HOT railway polyline edges. This class does
 * not infer track geometry by joining timetable stations: those straight
 * station-to-station chords are not railway alignments and are unsuitable for
 * a narrow GPS admission corridor.
 *
 * An empty geometry collection is explicitly unavailable: snapping returns
 * null and corridor checks return false. Callers must distinguish that state
 * from a populated matcher before enforcing a GPS rejection policy.
 */
class RailMapMatcher(segments: Iterable<RailSegment>) {
    private val segments: List<RailSegment> = segments
        .filter(::isValidIndiaSegment)
        .sortedBy { it.id }

    val hasGeometry: Boolean
        get() = segments.isNotEmpty()

    /**
     * Snap a valid India GPS coordinate to the nearest supplied rail edge.
     *
     * Returns null when the fix is invalid/outside the India bounds or no
     * usable railway edge is loaded. The nearest edge is returned even when
     * it is farther than the normal 200 m corridor; use
     * [isInsideRailCorridor] to apply that threshold.
     */
    fun snapToNearestSegment(lat: Double, lon: Double): SnapResult? {
        if (!isInsideIndiaBounds(lat, lon) || segments.isEmpty()) return null

        val referenceLatitudeRadians = Math.toRadians(lat)
        val metersPerRadianX = EARTH_RADIUS_METERS * cos(referenceLatitudeRadians)
        var best: SnapResult? = null

        for (segment in segments) {
            // Local equirectangular projection centered on the query fix. This
            // keeps the projected distances in metres and is stable over the
            // short local extents of individual railway polyline edges.
            val ax = Math.toRadians(segment.startLongitude - lon) * metersPerRadianX
            val ay = Math.toRadians(segment.startLatitude - lat) * EARTH_RADIUS_METERS
            val bx = Math.toRadians(segment.endLongitude - lon) * metersPerRadianX
            val by = Math.toRadians(segment.endLatitude - lat) * EARTH_RADIUS_METERS

            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            val fraction = if (lengthSquared <= DEGENERATE_SEGMENT_EPSILON) {
                0.0
            } else {
                (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
            }

            val projectedX = ax + fraction * dx
            val projectedY = ay + fraction * dy
            val distanceMeters = hypot(projectedX, projectedY)
            val snappedLatitude = segment.startLatitude +
                (segment.endLatitude - segment.startLatitude) * fraction
            val snappedLongitude = segment.startLongitude +
                (segment.endLongitude - segment.startLongitude) * fraction

            val candidate = SnapResult(
                latitude = snappedLatitude,
                longitude = snappedLongitude,
                segmentId = segment.id,
                distanceMeters = distanceMeters
            )
            val currentBest = best
            if (currentBest == null ||
                candidate.distanceMeters < currentBest.distanceMeters ||
                (candidate.distanceMeters == currentBest.distanceMeters &&
                    candidate.segmentId < currentBest.segmentId)
            ) {
                best = candidate
            }
        }

        return best
    }

    /** True only when a usable rail geometry exists and the nearest edge is within the threshold. */
    fun isInsideRailCorridor(
        lat: Double,
        lon: Double,
        maxDistanceMeters: Double = DEFAULT_CORRIDOR_METERS
    ): Boolean {
        if (!maxDistanceMeters.isFinite() || maxDistanceMeters < 0.0) return false
        val snap = snapToNearestSegment(lat, lon) ?: return false
        return snap.distanceMeters <= maxDistanceMeters
    }

    private fun isValidIndiaSegment(segment: RailSegment): Boolean =
        isInsideIndiaBounds(segment.startLatitude, segment.startLongitude) &&
            isInsideIndiaBounds(segment.endLatitude, segment.endLongitude)

    private fun isInsideIndiaBounds(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() &&
            lat in INDIA_MIN_LATITUDE..INDIA_MAX_LATITUDE &&
            lon in INDIA_MIN_LONGITUDE..INDIA_MAX_LONGITUDE

    companion object {
        const val DEFAULT_CORRIDOR_METERS = 200.0

        private const val EARTH_RADIUS_METERS = 6_371_008.8
        private const val DEGENERATE_SEGMENT_EPSILON = 1e-12

        // Conservative India data bounds used by the offline source pipeline.
        private const val INDIA_MIN_LATITUDE = 6.0
        private const val INDIA_MAX_LATITUDE = 37.0
        private const val INDIA_MIN_LONGITUDE = 68.0
        private const val INDIA_MAX_LONGITUDE = 98.0
    }
}
