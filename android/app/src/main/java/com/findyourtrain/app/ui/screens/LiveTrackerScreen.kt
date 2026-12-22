package com.findyourtrain.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.findyourtrain.app.core.sync.SupabaseSyncClient
import com.findyourtrain.app.core.tracking.AlarmMode
import com.findyourtrain.app.core.tracking.DeviceLocationProvider
import com.findyourtrain.app.core.tracking.DestinationAlarmConfig
import com.findyourtrain.app.core.tracking.TelephonyTrackerService
import com.findyourtrain.app.core.util.PlatformConsensus
import java.util.UUID
import com.findyourtrain.app.data.timetable.HybridLocationMatcher
import com.findyourtrain.app.data.timetable.PlatformDataEntity
import com.findyourtrain.app.data.timetable.StationRoutePoint
import com.findyourtrain.app.data.timetable.StopWithStationRow
import com.findyourtrain.app.data.timetable.TimetablePositionEstimate
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.timetable.TimetableSchedulePoint
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.user.SavedLiveTrainEntity
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.components.PlatformPickerSheet
import com.findyourtrain.app.ui.theme.RailBlue
import com.findyourtrain.app.ui.theme.SignalGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch


@Composable
private fun RailwayRouteProgress(
    stops: List<StopWithStationRow>,
    currentKm: Double
) {
    if (stops.isEmpty()) {
        Text("Loading route details…", style = MaterialTheme.typography.bodySmall)
        return
    }
    if (stops.size < 2) {
        Text("Route details are unavailable for this train.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val firstStop = stops.firstOrNull() ?: return
    val lastStop = stops.lastOrNull() ?: return
    val maxKm = lastStop.distanceKm.coerceAtLeast(0.001)
    val targetProgress = (currentKm / maxKm).toFloat().coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 900),
        label = "railway-train-progress"
    )
    val currentIndex = stops.indexOfFirst { it.distanceKm >= currentKm }
        .let { if (it == -1) stops.lastIndex else it }
    val previousStation = stops.getOrNull((currentIndex - 1).coerceAtLeast(0))
    val nextStation = stops.getOrNull(currentIndex)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Railway route", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(68.dp)) {
            val railStart = 12.dp
            val railTravel = (maxWidth - 24.dp).coerceAtLeast(0.dp)
            Canvas(modifier = Modifier.fillMaxWidth().height(40.dp)) {
                val startX = railStart.toPx()
                val endX = size.width - startX
                val railY1 = 19.dp.toPx()
                val railY2 = 25.dp.toPx()
                val baseColor = Color(0xFF94A3B8)
                drawLine(baseColor, androidx.compose.ui.geometry.Offset(startX, railY1), androidx.compose.ui.geometry.Offset(endX, railY1), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(baseColor, androidx.compose.ui.geometry.Offset(startX, railY2), androidx.compose.ui.geometry.Offset(endX, railY2), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                val progressX = startX + (endX - startX) * animatedProgress
                drawLine(RailBlue, androidx.compose.ui.geometry.Offset(startX, railY1), androidx.compose.ui.geometry.Offset(progressX, railY1), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(RailBlue, androidx.compose.ui.geometry.Offset(startX, railY2), androidx.compose.ui.geometry.Offset(progressX, railY2), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                val sleeperStep = 10.dp.toPx()
                var sleeperX = startX
                while (sleeperX <= endX) {
                    drawLine(Color(0xFF64748B), androidx.compose.ui.geometry.Offset(sleeperX, 14.dp.toPx()), androidx.compose.ui.geometry.Offset(sleeperX, 30.dp.toPx()), strokeWidth = 2.dp.toPx())
                    sleeperX += sleeperStep
                }
            }
            stops.forEachIndexed { index, stop ->
                val fraction = (stop.distanceKm / maxKm).toFloat().coerceIn(0f, 1f)
                val x = railStart + railTravel * fraction - 5.dp
                val markerColor = when {
                    index < currentIndex -> RailBlue
                    index == currentIndex -> SignalGreen
                    else -> Color(0xFF94A3B8)
                }
                Box(
                    modifier = Modifier
                        .offset(x = x, y = 15.dp)
                        .size(10.dp)
                        .background(markerColor, CircleShape)
                )
            }
            Box(
                modifier = Modifier
                    .offset(x = railStart + railTravel * animatedProgress - 13.dp, y = 0.dp)
                    .size(26.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("🚆", style = MaterialTheme.typography.labelMedium)
            }
        }
        Text(
            text = "${previousStation?.stationCode ?: firstStop.stationCode}  →  ${nextStation?.stationCode ?: lastStop.stationCode}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private data class CrowdsourcedRoutePosition(
    val distanceKm: Double,
    val nearestStationCode: String,
    val reportedAtMs: Long
)

private const val DEVICE_FIX_STALE_MS = 3 * 60_000L
private const val CROWD_FIX_STALE_MS = 5 * 60_000L
private const val CROWD_POLL_INTERVAL_MS = 60_000L

@Composable
fun LiveTrackerScreen(
    trainNo: Int,
    timetableDb: TimetableDatabase,
    userDb: UserDataDatabase
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locationProvider = remember(context) { DeviceLocationProvider(context) }
    var showLocationDisclosure by remember { mutableStateOf(false) }
    val trackingState by TelephonyTrackerService.state.collectAsState()

    var stops by remember { mutableStateOf<List<StopWithStationRow>>(emptyList()) }
    var trainRunDays by remember { mutableStateOf(127) }
    var timetableEstimate by remember { mutableStateOf<TimetablePositionEstimate?>(null) }
    var crowdsourcedPosition by remember(trainNo) { mutableStateOf<CrowdsourcedRoutePosition?>(null) }
    var clockNowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var coaches by remember { mutableStateOf<List<String>>(emptyList()) }
    var coachReversed by remember { mutableStateOf(false) }
    var shareLiveStatus by remember(trainNo) { mutableStateOf(false) }
    var pendingShareOptIn by remember(trainNo) { mutableStateOf(false) }
    var alarmMode by remember { mutableStateOf(AlarmMode.DISTANCE_KM) }
    var alarmThreshold by remember { mutableStateOf(15) }
    var pickerTarget by remember { mutableStateOf<StopWithStationRow?>(null) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }
    val syncClient = remember { SupabaseSyncClient() }
    val sessionHash = remember { UUID.randomUUID().toString().replace("-", "").take(16) }
    var pendingReports by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var showRouteMap by remember { mutableStateOf(false) }
    var showAllStops by remember { mutableStateOf(false) }
    var autoScrollToTrain by remember { mutableStateOf(true) }
    var autoStartAttemptedTrainNo by remember { mutableIntStateOf(0) }
    val timelineListState = rememberLazyListState()

    LaunchedEffect(trainNo, trackingState.trainNo, trackingState.isTracking, trackingState.isSharingLiveStatus) {
        shareLiveStatus = trackingState.isTracking &&
            trackingState.trainNo == trainNo &&
            trackingState.isSharingLiveStatus
    }

    LaunchedEffect(timelineListState) {
        timelineListState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                // A deliberate user drag temporarily suspends auto-follow so the
                // origin and destination remain freely browsable while the train moves.
                autoScrollToTrain = false
            }
        }
    }

    LaunchedEffect(trainNo) {
        // Do not let the previous train's route or crowd estimate leak into a new search.
        stops = emptyList()
        timetableEstimate = null
        crowdsourcedPosition = null
        if (trainNo > 0) {
            val openedAt = System.currentTimeMillis()
            val existing = userDb.dao().getSavedLiveTrain(trainNo)
            userDb.dao().upsertSavedLiveTrain(
                SavedLiveTrainEntity(
                    trainNo = trainNo,
                    addedAt = existing?.addedAt ?: openedAt,
                    lastOpenedAt = openedAt,
                    isCompleted = false
                )
            )
        }
        stops = timetableDb.dao().getScheduleWithPlatforms(trainNo)
        trainRunDays = timetableDb.dao().getTrainByNumber(trainNo)?.runDays ?: 127
        val rawLayout = timetableDb.dao().getCoachLayout(trainNo)?.composition
            ?: "ENG,GEN,S1,S2,B1,A1,GEN"
        coaches = rawLayout.split(",")
    }

    val displayedCoaches = if (coachReversed) coaches.reversed() else coaches
    val maxKm = stops.lastOrNull()?.distanceKm ?: 0.0

    LaunchedEffect(trainNo, stops, trainRunDays) {
        while (true) {
            val now = System.currentTimeMillis()
            clockNowMs = now
            val scheduledStops = stops.map { stop ->
                TimetableSchedulePoint(
                    stationCode = stop.stationCode,
                    stationName = stop.stationName,
                    arrivalMin = stop.arrivalMin,
                    departureMin = stop.departureMin,
                    distanceKm = stop.distanceKm
                )
            }
            // Re-evaluate on each IST clock tick so the bottom distance-to-next-stop
            // readout continues counting down during timetable-only operation.
            timetableEstimate = TimetablePositionEstimator.estimate(
                stops = scheduledStops,
                runDays = trainRunDays,
                nowMs = now
            )
            delay(1_000L)
        }
    }

    LaunchedEffect(trainNo, stops) {
        if (trainNo <= 0 || stops.size < 2) {
            crowdsourcedPosition = null
            return@LaunchedEffect
        }

        val route = stops.map { stop ->
            StationRoutePoint(
                stationCode = stop.stationCode,
                stationName = stop.stationName,
                latitude = stop.stationLat,
                longitude = stop.stationLon,
                distanceKm = stop.distanceKm
            )
        }
        while (true) {
            val now = System.currentTimeMillis()
            val current = TelephonyTrackerService.state.value
            val fixAgeMs = now - current.lastLiveFixAtMs
            val hasFreshDeviceFix = current.isTracking && current.trainNo == trainNo &&
                current.locationSource in setOf("GPS", "CELL-ID") &&
                current.lastLiveFixAtMs > 0L &&
                fixAgeMs in 0L..DEVICE_FIX_STALE_MS
            val hasFreshServiceCrowd = current.isTracking && current.trainNo == trainNo &&
                current.locationSource == "CROWDSOURCED" &&
                current.lastLiveFixAtMs > 0L &&
                fixAgeMs in 0L..CROWD_FIX_STALE_MS

            if (hasFreshDeviceFix || hasFreshServiceCrowd) {
                crowdsourcedPosition = null
            } else {
                // Read-only recent opt-in pings remain available even when the rider
                // declines device location permission and the foreground service cannot start.
                val crowd = syncClient.fetchLatestCrowdsourcedPosition(
                    trainNo = trainNo,
                    sinceMs = now - CROWD_FIX_STALE_MS
                )
                val recentCrowd = crowd?.takeIf { candidate ->
                    candidate.reportedAtMs <= now &&
                        now - candidate.reportedAtMs in 0L..CROWD_FIX_STALE_MS &&
                        (current.trainNo != trainNo || current.lastLiveFixAtMs <= 0L ||
                            candidate.reportedAtMs > current.lastLiveFixAtMs)
                }
                val snapped = recentCrowd?.let { candidate ->
                    HybridLocationMatcher.snapToRoute(
                        latitude = candidate.latitude,
                        longitude = candidate.longitude,
                        route = route
                    )
                }
                crowdsourcedPosition = if (recentCrowd != null && snapped != null) {
                    CrowdsourcedRoutePosition(
                        distanceKm = snapped.routeDistanceKm,
                        nearestStationCode = snapped.nearestStationCode,
                        reportedAtMs = recentCrowd.reportedAtMs
                    )
                } else null
            }
            delay(CROWD_POLL_INTERVAL_MS)
        }
    }

    val trackingFixAgeMs = clockNowMs - trackingState.lastLiveFixAtMs
    val hasFreshDevicePosition = trackingState.isTracking &&
        trackingState.trainNo == trainNo &&
        trackingState.locationSource in setOf("GPS", "CELL-ID") &&
        trackingState.lastLiveFixAtMs > 0L &&
        trackingFixAgeMs in 0L..DEVICE_FIX_STALE_MS
    val hasFreshServiceCrowdPosition = trackingState.isTracking &&
        trackingState.trainNo == trainNo &&
        trackingState.locationSource == "CROWDSOURCED" &&
        trackingState.lastLiveFixAtMs > 0L &&
        trackingFixAgeMs in 0L..CROWD_FIX_STALE_MS
    val hasFreshLivePosition = hasFreshDevicePosition || hasFreshServiceCrowdPosition
    val freshDirectCrowdPosition = if (!hasFreshDevicePosition && !hasFreshServiceCrowdPosition) {
        crowdsourcedPosition?.takeIf {
            clockNowMs - it.reportedAtMs in 0L..CROWD_FIX_STALE_MS
        }
    } else null
    val hasFreshDirectCrowdPosition = freshDirectCrowdPosition != null
    val liveFixAgeMs = if (hasFreshLivePosition) {
        trackingFixAgeMs.coerceAtLeast(0L)
    } else 0L
    val shortDeadReckoningKm = if (hasFreshLivePosition && trackingState.speedKmh > 0) {
        trackingState.speedKmh * (liveFixAgeMs / 3_600_000.0)
    } else 0.0
    val displayedKm = when {
        hasFreshDevicePosition || hasFreshServiceCrowdPosition ->
            trackingState.currentKm + shortDeadReckoningKm
        hasFreshDirectCrowdPosition -> freshDirectCrowdPosition?.distanceKm ?: 0.0
        timetableEstimate != null -> timetableEstimate?.distanceKm ?: 0.0
        trackingState.trainNo == trainNo && trackingState.isTracking &&
            trackingState.locationSource == "DEAD-RECKONING" -> trackingState.currentKm
        else -> 0.0
    }.coerceIn(0.0, maxKm.coerceAtLeast(0.0))
    val displayedSource = when {
        hasFreshDevicePosition || hasFreshServiceCrowdPosition -> trackingState.locationSource
        hasFreshDirectCrowdPosition -> "CROWDSOURCED"
        timetableEstimate != null -> "TIMETABLE"
        trackingState.trainNo == trainNo && trackingState.isTracking &&
            trackingState.locationSource == "DEAD-RECKONING" -> "DEAD-RECKONING"
        else -> "TIMETABLE-NO-RUN"
    }
    val sourceLabel = when (displayedSource) {
        "GPS" -> "Live (GPS)"
        "CELL-ID" -> "Live (Cell Tower)"
        "CROWDSOURCED" -> "Live (Crowdsourced)"
        "TIMETABLE" -> "Estimated (Timetable)"
        "TIMETABLE-NO-RUN" -> "Timetable · No active run"
        "DEAD-RECKONING" -> "Estimated (Dead Reckoning)"
        else -> displayedSource
    }
    val nearestRouteStationCode = when {
        hasFreshDevicePosition || hasFreshServiceCrowdPosition -> trackingState.nearestStationCode
        hasFreshDirectCrowdPosition -> crowdsourcedPosition?.nearestStationCode
        else -> timetableEstimate?.stationCode
    }
    val activePositionTimestampMs = when {
        hasFreshDevicePosition || hasFreshServiceCrowdPosition -> trackingState.lastLiveFixAtMs
        hasFreshDirectCrowdPosition -> crowdsourcedPosition?.reportedAtMs ?: 0L
        else -> 0L
    }
    val currentStopIndex = stops.indexOfFirst { it.distanceKm >= displayedKm }
        .let { if (it == -1 && stops.isNotEmpty()) stops.lastIndex else it }
    val currentSegmentStartIndex = if (stops.isEmpty()) -1 else
        stops.indexOfLast { it.distanceKm <= displayedKm }.coerceIn(0, (stops.size - 1).coerceAtLeast(0))
    val currentSegmentFraction = if (currentSegmentStartIndex >= 0 && currentSegmentStartIndex < stops.lastIndex) {
        val startKm = stops[currentSegmentStartIndex].distanceKm
        val endKm = stops[currentSegmentStartIndex + 1].distanceKm
        if (endKm > startKm) ((displayedKm - startKm) / (endKm - startKm)).toFloat().coerceIn(0f, 1f) else 0f
    } else 0f
    val animatedSegmentFraction by animateFloatAsState(
        targetValue = currentSegmentFraction,
        animationSpec = tween(850),
        label = "vertical-route-train-position"
    )
    val visibleStopIndices = remember(stops, currentSegmentStartIndex, showAllStops) {
        if (showAllStops || stops.size <= 8 || currentSegmentStartIndex < 0) {
            stops.indices.toList()
        } else {
            (listOf(0, 1, currentSegmentStartIndex - 1, currentSegmentStartIndex,
                currentSegmentStartIndex + 1, currentSegmentStartIndex + 2,
                stops.lastIndex - 1, stops.lastIndex)
                .filter { it in stops.indices }
                .distinct()
                .sorted())
        }
    }
    val hiddenStopCount = (stops.size - visibleStopIndices.size).coerceAtLeast(0)
    val nextStop = stops.firstOrNull { it.distanceKm > displayedKm + 0.05 } ?: stops.lastOrNull()
    val distanceToNextStopKm = nextStop?.let { (it.distanceKm - displayedKm).coerceAtLeast(0.0) } ?: 0.0
    val freshnessLabel = if (hasFreshLivePosition || hasFreshDirectCrowdPosition) {
        "Updated ${((clockNowMs - activePositionTimestampMs).coerceAtLeast(0L) / 1000L)}s ago"
    } else if (timetableEstimate != null) {
        "Offline timetable · refreshed now"
    } else {
        "No current position"
    }
    val scheduleVarianceMinutes = if (
        (hasFreshLivePosition || hasFreshDirectCrowdPosition) &&
        timetableEstimate != null &&
        (trackingState.speedKmh > 0 || hasFreshDirectCrowdPosition)
    ) {
        val actualKm = if (hasFreshDirectCrowdPosition) {
            freshDirectCrowdPosition?.distanceKm ?: trackingState.currentKm
        } else trackingState.currentKm
        val effectiveSpeed = trackingState.speedKmh.coerceAtLeast(1)
        timetableEstimate?.let { estimate ->
            ((estimate.distanceKm - actualKm) / effectiveSpeed * 60.0).roundToInt()
        }
    } else null
    val delayLabel = when {
        scheduleVarianceMinutes == null -> "Delay unavailable"
        scheduleVarianceMinutes > 3 -> "+${scheduleVarianceMinutes}m"
        else -> "On time"
    }

    fun startTrackingNow(shareOptIn: Boolean = shareLiveStatus) {
        val target = stops.lastOrNull()
        val alarm = target?.let {
            DestinationAlarmConfig(
                trainNo = trainNo,
                stationCode = it.stationCode,
                stationName = it.stationName,
                targetDistanceKm = it.distanceKm,
                mode = alarmMode,
                threshold = alarmThreshold
            )
        }
        val intent = TelephonyTrackerService.startIntent(
            context = context,
            trainNo = trainNo,
            maxRouteKm = maxKm,
            alarm = alarm,
            shareLiveStatus = shareOptIn
        )
        ContextCompat.startForegroundService(context, intent)
        statusFeedback = "Hybrid GPS + Cell-ID tracking started. GPS falls back to Cell-ID when unavailable."
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (locationProvider.hasLocationPermission()) {
            val shouldShare = pendingShareOptIn || shareLiveStatus
            pendingShareOptIn = false
            shareLiveStatus = shouldShare
            startTrackingNow(shareOptIn = shouldShare)
        } else {
            pendingShareOptIn = false
            shareLiveStatus = false
            statusFeedback = "Location permission denied. Device-based GPS and Cell-ID matching are unavailable; read-only community and timetable estimates can still be shown."
        }
    }

    // Entering a train's live screen automatically requests the best on-device source.
    // The service itself prioritizes GPS, Cell-ID, recent opt-in crowdsourced positions,
    // then the offline IST timetable; no local PNR data is involved.
    LaunchedEffect(trainNo, stops.size, trackingState.trainNo, trackingState.isTracking) {
        if (trainNo > 0 && stops.isNotEmpty() &&
            trackingState.trainNo != trainNo && autoStartAttemptedTrainNo != trainNo
        ) {
            autoStartAttemptedTrainNo = trainNo
            if (locationProvider.hasLocationPermission()) {
                startTrackingNow()
            } else {
                showLocationDisclosure = true
            }
        }
    }

    LaunchedEffect(trainNo, currentSegmentStartIndex, visibleStopIndices, autoScrollToTrain) {
        if (autoScrollToTrain && currentSegmentStartIndex >= 0 && visibleStopIndices.isNotEmpty()) {
            val visibleIndex = visibleStopIndices.indexOf(currentSegmentStartIndex).coerceAtLeast(0)
            timelineListState.animateScrollToItem(2 + visibleIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        state = timelineListState,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        // Header & Foreground Service Controls
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Train ${trainNo.toString().padStart(5, '0')}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = sourceLabel,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    nearestRouteStationCode?.let { stationCode ->
                        Text(
                            text = "Nearest route station: $stationCode",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = String.format("%.1f / %.1f km · %d km/h", displayedKm, maxKm, if (hasFreshLivePosition) trackingState.speedKmh else 0),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (hasFreshDevicePosition) "Direction: ${trackingState.direction.name.lowercase()} · Confidence: ${trackingState.confidenceLabel} · ${trackingState.recentPings.size}/5 cells buffered" else if (hasFreshServiceCrowdPosition || hasFreshDirectCrowdPosition) "Position matched from a recent rider opt-in ping; your own location is not required to read it." else if (timetableEstimate != null) "Position estimated from the offline DataMeet timetable in IST." else if (displayedSource == "DEAD-RECKONING") "Position extrapolated from the last local fix." else "No active run at the current IST time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = { scope.launch { timelineListState.animateScrollToItem(1) } },
                            label = { Text("Coach") }
                        )
                        FilterChip(
                            selected = showRouteMap,
                            onClick = { showRouteMap = !showRouteMap },
                            label = { Text("Map") }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { scope.launch { timelineListState.animateScrollToItem(0) } },
                            label = { Text("Alarm") }
                        )
                        FilterChip(
                            selected = autoScrollToTrain,
                            onClick = { autoScrollToTrain = !autoScrollToTrain },
                            label = { Text("Auto") }
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = delayLabel,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (showRouteMap) {
                        TrainRouteMap(stops = stops, currentKm = displayedKm, delayLabel = delayLabel, context = context)
                    } else if (stops.isEmpty()) {
                        Text(
                            "Loading route details…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (stops.size >= 2) {
                        val firstStop = stops.firstOrNull()
                        val lastStop = stops.lastOrNull()
                        if (firstStop != null && lastStop != null) {
                            Text(
                                text = "${firstStop.stationName} → ${lastStop.stationName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            "Route details are unavailable for this train.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val hasLocationPermission =
                                    locationProvider.hasLocationPermission()
                                if (hasLocationPermission) {
                                    startTrackingNow()
                                } else {
                                    showLocationDisclosure = true
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (trackingState.isTracking) "Update Alarm" else "Start Live")
                        }
                        OutlinedButton(
                            onClick = {
                                val stopIntent = Intent(context, TelephonyTrackerService::class.java).apply {
                                    action = TelephonyTrackerService.ACTION_STOP
                                }
                                context.startService(stopIntent)
                                statusFeedback = "Tracking stopped."
                            }
                        ) {
                            Text("Stop")
                        }
                    }

                    // Manual Arrived / Departed buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val nextStop = stops.firstOrNull { it.distanceKm >= displayedKm } ?: stops.lastOrNull()
                                if (nextStop != null) {
                                    context.startService(
                                        Intent(context, TelephonyTrackerService::class.java).apply {
                                            action = TelephonyTrackerService.ACTION_MANUAL_REPORT
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_KM, nextStop.distanceKm)
                                        }
                                    )
                                    statusFeedback = "Reported arrived at ${nextStop.stationCode}."
                                    if (shareLiveStatus) {
                                        scope.launch {
                                            syncClient.sendManualReport(trainNo, nextStop.stationCode, "ARRIVED")
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Arrived")
                        }
                        OutlinedButton(
                            onClick = {
                                val currentStop = stops.lastOrNull { it.distanceKm <= displayedKm } ?: stops.firstOrNull()
                                if (currentStop != null) {
                                    context.startService(
                                        Intent(context, TelephonyTrackerService::class.java).apply {
                                            action = TelephonyTrackerService.ACTION_MANUAL_REPORT
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_KM, currentStop.distanceKm + 0.5)
                                        }
                                    )
                                    statusFeedback = "Reported departed from ${currentStop.stationCode}."
                                    if (shareLiveStatus) {
                                        scope.launch {
                                            syncClient.sendManualReport(trainNo, currentStop.stationCode, "DEPARTED")
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Departed")
                        }
                    }

                    // Destination Alarm Mode Chips
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = alarmMode == AlarmMode.DISTANCE_KM,
                            onClick = {
                                alarmMode = AlarmMode.DISTANCE_KM
                                alarmThreshold = 15
                            },
                            label = { Text("Alarm: 15 km") }
                        )
                        FilterChip(
                            selected = alarmMode == AlarmMode.TIME_MIN,
                            onClick = {
                                alarmMode = AlarmMode.TIME_MIN
                                alarmThreshold = 20
                            },
                            label = { Text("Alarm: 20 min") }
                        )
                    }

                    Text(
                        text = "Community sharing remains off until you explicitly choose Yes below. PNRs stay on this device.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (statusFeedback != null) {
                        Text(
                            text = statusFeedback.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = RailBlue
                        )
                    }
                }
            }
        }

        // Coach Position Strip with Reversal Toggle
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (coachReversed) "Coaches (Reversed)" else "Coaches (ENG → Rear)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(onClick = { coachReversed = !coachReversed }) {
                            Text("Reverse")
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        displayedCoaches.forEach { coach ->
                            val isEng = coach == "ENG"
                            Surface(
                                color = if (isEng) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = coach,
                                    color = if (isEng) Color.White else MaterialTheme.colorScheme.onSurface,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                    if (stops.size > 8) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (showAllStops) "All ${stops.size} stations shown" else "• $hiddenStopCount intermediate stations",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { showAllStops = !showAllStops }) {
                                Text(if (showAllStops) "Collapse" else "Show all")
                            }
                        }
                    }
                }
            }
        }

        // Full origin-to-destination connected vertical rail. The animated marker is
        // interpolated along the current station segment and auto-scrolls with the source.
        itemsIndexed(visibleStopIndices, key = { _, stopIndex -> stops[stopIndex].stopSeq }) { visibleIndex, stopIndex ->
            val stop = stops[stopIndex]
            val passed = stopIndex < currentSegmentStartIndex
            val current = stopIndex == currentSegmentStartIndex
            val trust = PlatformConsensus.evaluateBadge(
                platformNo = stop.platformNo,
                fallbackHint = stop.platformHint,
                source = stop.platformSource,
                confidenceCount = stop.confidenceCount,
                lastVerifiedAt = stop.lastVerifiedAt
            )
            val dayOffset = (maxOf(stop.arrivalMin, stop.departureMin).coerceAtLeast(0) / 1440)
            val serviceDate = LocalDate.now(TimetablePositionEstimator.IST).plusDays(dayOffset.toLong())
            val dateLabel = serviceDate.format(DateTimeFormatter.ofPattern("MMM d, EEE", Locale.getDefault()))
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(88.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier.width(34.dp).height(88.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val centerX = size.width / 2f
                            val railColor = when {
                                passed -> RailBlue.copy(alpha = 0.65f)
                                current -> SignalGreen
                                else -> Color(0xFF94A3B8)
                            }
                            drawLine(
                                color = railColor,
                                start = Offset(centerX - 3.dp.toPx(), 0f),
                                end = Offset(centerX - 3.dp.toPx(), size.height),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = railColor,
                                start = Offset(centerX + 3.dp.toPx(), 0f),
                                end = Offset(centerX + 3.dp.toPx(), size.height),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            var sleeperY = 2.dp.toPx()
                            while (sleeperY < size.height) {
                                drawLine(
                                    color = railColor.copy(alpha = 0.75f),
                                    start = Offset(centerX - 7.dp.toPx(), sleeperY),
                                    end = Offset(centerX + 7.dp.toPx(), sleeperY),
                                    strokeWidth = 1.5.dp.toPx()
                                )
                                sleeperY += 9.dp.toPx()
                            }
                        }
                        if (current) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 12.dp + 48.dp * animatedSegmentFraction)
                                    .size(26.dp)
                                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("🚆", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(12.dp)
                                    .background(
                                        color = when {
                                            passed -> RailBlue
                                            else -> Color(0xFFCBD5E1)
                                        },
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "${stop.stationName} (${stop.stationCode})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (passed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Day ${dayOffset + 1} – $dateLabel · ${stop.distanceKm.toInt()} km",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = trust.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (trust.isVerifiedRecent) SignalGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { pickerTarget = stop }) {
                                Text("Wrong?")
                            }
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        Text(
                            text = PlatformConsensus.formatMinutes(stop.arrivalMin),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${stop.distanceKm.toInt()} km",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
        tonalElevation = 3.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${distanceToNextStopKm.roundToInt()} km to ${nextStop?.stationName ?: "destination"} · $freshnessLabel",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Inside this train?", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            if (trackingState.isTracking && trackingState.trainNo == trainNo) {
                                shareLiveStatus = true
                                context.startService(
                                    Intent(context, TelephonyTrackerService::class.java).apply {
                                        action = TelephonyTrackerService.ACTION_UPDATE_SHARING
                                        putExtra(TelephonyTrackerService.EXTRA_SHARE_LIVE_STATUS, true)
                                    }
                                )
                            } else if (locationProvider.hasLocationPermission()) {
                                shareLiveStatus = true
                                startTrackingNow(shareOptIn = true)
                            } else {
                                // Do not visually or functionally opt in until the rider
                                // grants the location permission needed for their own pings.
                                pendingShareOptIn = true
                                showLocationDisclosure = true
                            }
                            statusFeedback = "Live sharing is opt-in. You can turn it off by choosing No."
                        }
                    ) { Text(if (shareLiveStatus) "Yes ✓" else "Yes") }
                    TextButton(
                        onClick = {
                            shareLiveStatus = false
                            pendingShareOptIn = false
                            if (trackingState.isTracking && trackingState.trainNo == trainNo) {
                                context.startService(
                                    Intent(context, TelephonyTrackerService::class.java).apply {
                                        action = TelephonyTrackerService.ACTION_UPDATE_SHARING
                                        putExtra(TelephonyTrackerService.EXTRA_SHARE_LIVE_STATUS, false)
                                    }
                                )
                            }
                            statusFeedback = "Live sharing is off."
                        }
                    ) { Text(if (shareLiveStatus) "No" else "No ✓") }
                }
            }
        }
    }
    }

    pickerTarget?.let { target ->
        PlatformPickerSheet(
            stationCode = target.stationCode,
            stationName = target.stationName,
            currentPlatform = target.platformNo ?: target.platformHint ?: "—",
            coachReversed = coachReversed,
            onToggleCoachReverse = { coachReversed = !coachReversed },
            onSelectPlatform = { pf ->
                scope.launch {
                    val existing = timetableDb.dao().getPlatformData(trainNo, target.stationCode)
                    val reportKey = "$trainNo:${target.stationCode}:$pf"
                    val priorPending = pendingReports[reportKey] ?: 0
                    val decision = PlatformConsensus.applyReport(
                        currentPlatformNo = existing?.platformNo ?: target.platformHint,
                        currentSource = existing?.source,
                        currentConfidenceCount = existing?.confidenceCount ?: 0,
                        chosenPlatform = pf,
                        pendingMatchCount = priorPending
                    )
                    if (decision.promoted) {
                        pendingReports = pendingReports - reportKey
                        timetableDb.dao().upsertPlatformData(
                            PlatformDataEntity(
                                trainNo = trainNo,
                                stationCode = target.stationCode,
                                platformNo = decision.platformNo,
                                source = decision.source,
                                confidenceCount = decision.confidenceCount,
                                lastVerifiedAt = decision.lastVerifiedAt
                            )
                        )
                        stops = timetableDb.dao().getScheduleWithPlatforms(trainNo)
                        statusFeedback = "Verified PF ${decision.platformNo} ✓ for ${target.stationCode} (${decision.confidenceCount} riders)."
                    } else {
                        val nextCount = priorPending + 1
                        pendingReports = pendingReports + (reportKey to nextCount)
                        statusFeedback = "Queued PF $pf for ${target.stationCode} ($nextCount/${PlatformConsensus.CONSENSUS_THRESHOLD} reports needed)."
                    }
                    syncClient.submitPlatformReport(trainNo, target.stationCode, pf, sessionHash)
                }
                pickerTarget = null
            },
            onDismiss = { pickerTarget = null }
        )
    }

    if (showLocationDisclosure) {
        AlertDialog(
            onDismissRequest = {
                showLocationDisclosure = false
                if (pendingShareOptIn) {
                    pendingShareOptIn = false
                    shareLiveStatus = false
                }
            },
            title = { Text("Enable location for hybrid tracking?") },
            text = {
                Text(
                    "Find Your Train first tries on-device GPS, then local Cell-ID matching against towers.db. " +
                        "If neither is fresh it checks recent opt-in community positions, then the offline IST timetable. " +
                        "Android may also ask for Phone permission solely for Cell-ID updates; call state and phone numbers are not read. " +
                        "Your saved PNRs and active train list stay on this device. Community pings are sent only after you choose Yes."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLocationDisclosure = false
                    val trackingPermissions = buildList {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            add(Manifest.permission.READ_PHONE_STATE)
                        }
                    }
                    locationPermissionLauncher.launch(trackingPermissions.toTypedArray())
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showLocationDisclosure = false
                    if (pendingShareOptIn) {
                        pendingShareOptIn = false
                        shareLiveStatus = false
                    }
                }) { Text("Not now") }
            }
        )
    }
}
