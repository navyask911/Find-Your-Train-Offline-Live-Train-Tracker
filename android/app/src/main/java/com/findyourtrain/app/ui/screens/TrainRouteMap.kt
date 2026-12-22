package com.findyourtrain.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.findyourtrain.app.data.timetable.StopWithStationRow
import kotlin.math.hypot

/**
 * Offline map preview based on the geocoded timetable station sequence. The bundled database
 * does not store an HDX polyline, so this draws a connected station-coordinate route approximation.
 */
@Composable
fun TrainRouteMap(stops: List<StopWithStationRow>, currentKm: Double, delayLabel: String, context: Context) {
    val route = remember(stops) {
        stops.filter { it.stationLat.isFinite() && it.stationLon.isFinite() &&
            it.stationLat in -90.0..90.0 && it.stationLon in -180.0..180.0 &&
            !(it.stationLat == 0.0 && it.stationLon == 0.0) }
    }
    var selectedStop by remember(stops) { mutableStateOf<StopWithStationRow?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val totalDistance = ((route.lastOrNull()?.distanceKm ?: 0.0) -
        (route.firstOrNull()?.distanceKm ?: 0.0)).coerceAtLeast(0.001)
    val targetProgress = ((currentKm - (route.firstOrNull()?.distanceKm ?: 0.0)) / totalDistance)
        .toFloat().coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(850),
        label = "route-map-train-marker"
    )
    val routeColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
    val passedRouteColor = MaterialTheme.colorScheme.primary
    val currentRouteColor = MaterialTheme.colorScheme.tertiary
    val passedStationColor = MaterialTheme.colorScheme.primary
    val upcomingStationColor = MaterialTheme.colorScheme.onSurfaceVariant
    val trainColor = MaterialTheme.colorScheme.tertiary
    val markerInnerColor = MaterialTheme.colorScheme.surface

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Offline station-to-station route", style = MaterialTheme.typography.titleSmall)
        Text(
            "The polyline follows geocoded stops in the bundled timetable; the live marker moves along this route.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (route.size < 2) {
            Text(
                "This route has insufficient station coordinates for a map preview.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(226.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(route, canvasSize) {
                        detectTapGestures { tap ->
                            val points = projectedRoutePoints(route, canvasSize.width.toFloat(), canvasSize.height.toFloat())
                            selectedStop = points.indices.minByOrNull { index ->
                                val point = points[index]
                                hypot((point.x - tap.x).toDouble(), (point.y - tap.y).toDouble())
                            }?.let(route::get)
                        }
                    }
            ) {
                val points = projectedRoutePoints(route, size.width, size.height)
                if (points.size >= 2) {
                    val markerDistance = route.first().distanceKm + totalDistance * animatedProgress
                    val segmentStart = route.indexOfLast { it.distanceKm <= markerDistance }
                        .coerceIn(0, route.lastIndex - 1)
                    // Draw each route segment with passed/current/upcoming styling while
                    // retaining one continuous station-to-station polyline.
                    for (index in 0 until points.lastIndex) {
                        val segmentColor = when {
                            index < segmentStart -> passedRouteColor
                            index == segmentStart -> currentRouteColor
                            else -> routeColor
                        }
                        drawLine(
                            color = segmentColor,
                            start = points[index],
                            end = points[index + 1],
                            strokeWidth = 5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    points.forEachIndexed { index, point ->
                        val stationColor = when {
                            index < segmentStart -> passedStationColor
                            index == segmentStart || index == segmentStart + 1 -> currentRouteColor
                            else -> upcomingStationColor
                        }
                        drawCircle(
                            color = stationColor,
                            radius = if (index == 0 || index == points.lastIndex) 7.dp.toPx() else 4.dp.toPx(),
                            center = point
                        )
                    }
                    val a = route[segmentStart]
                    val b = route[segmentStart + 1]
                    val segmentLength = (b.distanceKm - a.distanceKm).coerceAtLeast(0.001)
                    val fraction = ((markerDistance - a.distanceKm) / segmentLength).toFloat().coerceIn(0f, 1f)
                    val firstPoint = points[segmentStart]
                    val secondPoint = points[segmentStart + 1]
                    val trainPoint = Offset(
                        firstPoint.x + (secondPoint.x - firstPoint.x) * fraction,
                        firstPoint.y + (secondPoint.y - firstPoint.y) * fraction
                    )
                    drawCircle(color = trainColor, radius = 10.dp.toPx(), center = trainPoint)
                    drawCircle(color = markerInnerColor, radius = 4.dp.toPx(), center = trainPoint)
                }
            }
            selectedStop?.let { stop ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp)) {
                    Text(
                        text = "${stop.stationName} · ${formatStationTime(stop.arrivalMin)} · $delayLabel",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val origin = route.first()
                        val destination = route.last()
                        val url = "https://www.google.com/maps/dir/?api=1" +
                            "&origin=${origin.stationLat},${origin.stationLon}" +
                            "&destination=${destination.stationLat},${destination.stationLon}"
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Open in Google Maps") }
            }
        }
    }
}

private fun projectedRoutePoints(route: List<StopWithStationRow>, width: Float, height: Float): List<Offset> {
    if (route.isEmpty() || width <= 0f || height <= 0f) return emptyList()
    val minLat = route.minOf { it.stationLat }
    val maxLat = route.maxOf { it.stationLat }
    val minLon = route.minOf { it.stationLon }
    val maxLon = route.maxOf { it.stationLon }
    val latSpan = (maxLat - minLat).coerceAtLeast(0.02)
    val lonSpan = (maxLon - minLon).coerceAtLeast(0.02)
    val paddingX = width * 0.09f
    val paddingY = height * 0.10f
    val drawWidth = (width - paddingX * 2f).coerceAtLeast(1f)
    val drawHeight = (height - paddingY * 2f).coerceAtLeast(1f)
    return route.map { stop ->
        Offset(
            x = paddingX + ((stop.stationLon - minLon) / lonSpan).toFloat() * drawWidth,
            y = height - paddingY - ((stop.stationLat - minLat) / latSpan).toFloat() * drawHeight
        )
    }
}

private fun formatStationTime(minutes: Int): String {
    if (minutes < 0) return "—"
    val dayOffset = minutes / 1440
    val minuteOfDay = minutes % 1440
    val time = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)
    return if (dayOffset > 0) "$time +${dayOffset}d" else time
}
