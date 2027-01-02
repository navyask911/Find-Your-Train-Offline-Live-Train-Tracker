package com.findyourtrain.app.ui.screens

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.widget.Toast
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import java.io.File
import java.time.Instant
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Slider
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.findyourtrain.app.R
import com.findyourtrain.app.core.sync.SupabaseSyncClient
import com.findyourtrain.app.core.sync.selectPlatformConsensus
import com.findyourtrain.app.core.tracking.AlarmMode
import com.findyourtrain.app.core.tracking.alarmPermissionBannerVisibility
import com.findyourtrain.app.core.tracking.destinationAlarmActionLabel
import com.findyourtrain.app.core.tracking.resolveDestinationAlarmUiStationCode
import com.findyourtrain.app.core.tracking.ActiveTrainSelectionPreferences
import com.findyourtrain.app.core.tracking.DeviceLocationProvider
import com.findyourtrain.app.core.tracking.DestinationAlarmConfig
import com.findyourtrain.app.core.tracking.JourneyProgressCalculator
import com.findyourtrain.app.core.tracking.JourneyProgressStop
import com.findyourtrain.app.core.tracking.TelephonyTrackerService
import com.findyourtrain.app.core.tracking.TrackingStartButtonTone
import com.findyourtrain.app.core.tracking.trackingStartButtonPresentation
import com.findyourtrain.app.core.tracking.selectDestinationAlarmStation
import com.findyourtrain.app.core.util.PlatformConsensus
import com.findyourtrain.app.core.util.PlatformChangeAlertPolicy
import com.findyourtrain.app.data.timetable.HybridLocationMatcher
import com.findyourtrain.app.data.timetable.PlatformDataEntity
import com.findyourtrain.app.data.timetable.StationRoutePoint
import com.findyourtrain.app.data.timetable.StopWithStationRow
import com.findyourtrain.app.data.timetable.StopHaltCalculator
import com.findyourtrain.app.data.timetable.StopHaltType
import com.findyourtrain.app.data.timetable.TimetablePositionEstimate
import com.findyourtrain.app.data.timetable.TimetableRunState
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.timetable.TimetableSchedulePoint
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.timetable.TimetablePatchOverlay
import com.findyourtrain.app.data.user.SavedLiveTrainEntity
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.components.PlatformPickerSheet
import com.findyourtrain.app.ui.components.resolvePlatformValue
import com.findyourtrain.app.ui.components.platformChipLabel
import com.findyourtrain.app.ui.notifications.PlatformChangeAlertNotifier
import com.findyourtrain.app.ui.theme.RailBlue
import com.findyourtrain.app.ui.theme.SignalGreen
import com.findyourtrain.app.ui.theme.SignalRed
import com.findyourtrain.app.ui.theme.RailBlueSoft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private fun Context.hasBatteryOptimizationExemption(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        runCatching {
            (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(packageName)
        }.getOrDefault(false)

private fun Context.canShowFullScreenAlarmIntent(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        runCatching {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .canUseFullScreenIntent()
        }.getOrDefault(false)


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

private const val DEVICE_FIX_STALE_MS = 3 * 60_000L
private const val COMMUNITY_POSITION_FRESH_MS = 10 * 60_000L
private const val PLATFORM_CONSENSUS_REFRESH_MS = 60_000L
private const val PLATFORM_CHANGE_ALERT_PREFERENCES = "platform_change_alert_dedup"
private const val PLATFORM_CHANGE_ALERT_KEYS = "alerted_change_keys"

private data class CommunityRoutePosition(
    val distanceKm: Double,
    val stationCode: String,
    val reportedAtMs: Long
)

@Composable
fun LiveTrackerScreen(
    activeTrain: SavedLiveTrainEntity?,
    timetableDb: TimetableDatabase,
    userDb: UserDataDatabase,
    onSearchTrain: () -> Unit,
    autoStartSuppressed: Boolean,
    journeyStartDate: LocalDate?,
    onJourneyStartDateChange: (LocalDate) -> Unit,
    onTrackingStartRequested: () -> Unit
) {
    if (activeTrain == null || activeTrain.trainNo <= 0 || activeTrain.isCompleted) {
        Box(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = stringResource(R.string.live_track_no_train_selected),
                    style = MaterialTheme.typography.titleLarge
                )
                Button(onClick = onSearchTrain) {
                    Text(stringResource(R.string.live_track_search_train))
                }
            }
        }
        return
    }
    LiveTrackerContent(
        trainNo = activeTrain.trainNo,
        timetableDb = timetableDb,
        userDb = userDb,
        autoStartSuppressed = autoStartSuppressed,
        journeyStartDate = journeyStartDate,
        onJourneyStartDateChange = onJourneyStartDateChange,
        onTrackingStartRequested = onTrackingStartRequested
    )
}

@Composable
private fun LiveTrackerContent(
    trainNo: Int,
    timetableDb: TimetableDatabase,
    userDb: UserDataDatabase,
    autoStartSuppressed: Boolean,
    journeyStartDate: LocalDate?,
    onJourneyStartDateChange: (LocalDate) -> Unit,
    onTrackingStartRequested: () -> Unit
) {
    val context = LocalContext.current
    val timetablePatchOverlay = remember(context) {
        TimetablePatchOverlay.load(File(context.filesDir, TimetablePatchOverlay.FILE_NAME))
    }
    val scope = rememberCoroutineScope()
    val locationProvider = remember(context) { DeviceLocationProvider(context) }
    val syncClient = remember(context) { SupabaseSyncClient() }
    val platformChangeAlertPreferences = remember(context) {
        context.getSharedPreferences(PLATFORM_CHANGE_ALERT_PREFERENCES, Context.MODE_PRIVATE)
    }
    val platformChangeAlertPolicy = remember(platformChangeAlertPreferences) {
        PlatformChangeAlertPolicy(
            previouslyAlertedKeys = platformChangeAlertPreferences
                .getStringSet(PLATFORM_CHANGE_ALERT_KEYS, emptySet())
                .orEmpty()
        )
    }
    val platformConsensusMutex = remember { Mutex() }
    var showLocationDisclosure by remember { mutableStateOf(false) }
    var showShareLiveStatusConsent by remember { mutableStateOf(false) }
    var pendingAlarmConfig by remember(trainNo) { mutableStateOf<DestinationAlarmConfig?>(null) }
    var shareLiveStatus by remember(trainNo) { mutableStateOf(false) }
    var communityRoutePosition by remember(trainNo) { mutableStateOf<CommunityRoutePosition?>(null) }
    val trackingState by TelephonyTrackerService.state.collectAsState()
    val destinationAlarmArmed by TelephonyTrackerService.destinationAlarmArmedState.collectAsState()
    val destinationAlarmArmedForTrain = trackingState.isTracking &&
        trackingState.trainNo == trainNo && destinationAlarmArmed

    LaunchedEffect(trainNo, trackingState.trainNo, trackingState.isTracking, trackingState.isLiveStatusSharing) {
        shareLiveStatus = trackingState.isTracking &&
            trackingState.trainNo == trainNo &&
            trackingState.isLiveStatusSharing
    }

    var stops by remember { mutableStateOf<List<StopWithStationRow>>(emptyList()) }
    var trainName by remember(trainNo) { mutableStateOf("Train $trainNo") }
    var trainRunDays by remember { mutableStateOf(127) }
    var timetableEstimate by remember { mutableStateOf<TimetablePositionEstimate?>(null) }
    var clockNowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var coaches by remember { mutableStateOf<List<String>>(emptyList()) }
    var coachReversed by remember { mutableStateOf(false) }
    var selectedCoach by remember(trainNo) { mutableStateOf("H1") }
    var alarmMode by remember { mutableStateOf(AlarmMode.DISTANCE_KM) }
    var alarmThreshold by remember { mutableStateOf(15) }
    var alarmStation by remember(trainNo) { mutableStateOf<StopWithStationRow?>(null) }
    val destinationAlarmUiStationCode = resolveDestinationAlarmUiStationCode(
        isArmed = destinationAlarmArmedForTrain,
        activeAlarmStationCode = trackingState.activeAlarmStation,
        selectedStationCode = alarmStation?.stationCode,
        finalStationCode = stops.lastOrNull()?.stationCode
    )
    val destinationAlarmUiStationName = stops.firstOrNull {
        it.stationCode == destinationAlarmUiStationCode
    }?.stationName ?: destinationAlarmUiStationCode ?: "destination"
    var batteryOptimizationExempt by remember(context) {
        mutableStateOf(context.hasBatteryOptimizationExemption())
    }
    var fullScreenIntentAllowed by remember(context) {
        mutableStateOf(context.canShowFullScreenAlarmIntent())
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val permissionObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryOptimizationExempt = context.hasBatteryOptimizationExemption()
                fullScreenIntentAllowed = context.canShowFullScreenAlarmIntent()
            }
        }
        lifecycleOwner.lifecycle.addObserver(permissionObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(permissionObserver)
        }
    }
    val alarmPermissionBanners = alarmPermissionBannerVisibility(
        apiLevel = Build.VERSION.SDK_INT,
        batteryOptimizationExempt = batteryOptimizationExempt,
        fullScreenIntentAllowed = fullScreenIntentAllowed
    )
    var pickerTarget by remember { mutableStateOf<StopWithStationRow?>(null) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }
    var routeLoadError by remember { mutableStateOf<String?>(null) }
    var pendingReports by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var isPlatformSubmitting by remember { mutableStateOf(false) }
    var platformPickerMessage by remember { mutableStateOf<String?>(null) }
    var showRouteMap by remember { mutableStateOf(false) }
    var showAllStops by remember { mutableStateOf(false) }
    var autoScrollToTrain by remember { mutableStateOf(true) }
    var autoStartAttemptedTrainNo by remember { mutableIntStateOf(0) }
    val timelineListState = rememberLazyListState()

    suspend fun refreshPlatformConsensus(
        requestedTarget: StopWithStationRow,
        showLoadError: Boolean
    ) {
        platformConsensusMutex.withLock {
            try {
                val reports = syncClient.fetchRecentPlatformReports(
                    trainNo,
                    requestedTarget.stationCode
                )
                if (reports == null) {
                    if (showLoadError) {
                        platformPickerMessage = "Community platform counts could not be loaded. Try again when online."
                    }
                    return@withLock
                }

                val consensus = selectPlatformConsensus(reports)
                if (consensus != null) {
                    // Read the latest local platform before comparing; a Compose
                    // effect may hold a target captured before another refresh.
                    val currentStops = timetablePatchOverlay.applyTo(trainNo, timetableDb.dao().getScheduleWithPlatforms(trainNo))
                    val currentTarget = currentStops.firstOrNull {
                        it.stationCode.equals(requestedTarget.stationCode, ignoreCase = true)
                    } ?: requestedTarget
                    val expectedPlatform = resolvePlatformValue(
                        currentTarget.platformNo,
                        currentTarget.platformHint
                    )

                    if (PlatformChangeAlertNotifier.canNotify(context)) {
                        val alert = platformChangeAlertPolicy.evaluate(
                            trainNo = trainNo,
                            stationCode = currentTarget.stationCode,
                            expectedPlatform = expectedPlatform,
                            consensusPlatform = consensus.platformNo
                        )
                        if (alert != null) {
                            platformChangeAlertPreferences.edit()
                                .putStringSet(
                                    PLATFORM_CHANGE_ALERT_KEYS,
                                    platformChangeAlertPolicy.snapshotAlertedKeys()
                                )
                                .apply()
                            PlatformChangeAlertNotifier.notify(
                                context = context,
                                alert = alert,
                                stationName = currentTarget.stationName,
                                reportCount = consensus.reportCount
                            )
                        }
                    }

                    // Keep the existing local cache refresh behavior after the
                    // comparison/alert, so later reads use the current consensus.
                    timetableDb.dao().upsertPlatformData(
                        PlatformDataEntity(
                            trainNo = trainNo,
                            stationCode = currentTarget.stationCode,
                            platformNo = consensus.platformNo,
                            source = "USER_CONFIRMED",
                            confidenceCount = consensus.reportCount,
                            lastVerifiedAt = consensus.lastReportedAtMs
                        )
                    )
                    stops = timetablePatchOverlay.applyTo(trainNo, timetableDb.dao().getScheduleWithPlatforms(trainNo))
                }

                val stationPrefix = "$trainNo:${requestedTarget.stationCode}:"
                pendingReports = pendingReports.filterKeys { !it.startsWith(stationPrefix) } +
                    reports.associate { report ->
                        "$stationPrefix${report.platformNo}" to report.reportCount
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (showLoadError) {
                    platformPickerMessage = "Community platform counts could not be loaded. Try again when online."
                }
            }
        }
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
        trainName = "Train $trainNo"
        alarmStation = null
        timetableEstimate = null
        routeLoadError = null
        if (trainNo <= 0) {
            routeLoadError = "Enter a valid train number to load its offline route."
            return@LaunchedEffect
        }
        try {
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
            val master = timetableDb.dao().getTrainByNumber(trainNo)
            trainName = master?.name ?: "Train $trainNo"
            stops = timetablePatchOverlay.applyTo(trainNo, timetableDb.dao().getScheduleWithPlatforms(trainNo))
            alarmStation = stops.lastOrNull()
            trainRunDays = master?.runDays ?: 127
            val rawLayout = timetableDb.dao().getCoachLayout(trainNo)?.composition
                ?: "ENG,GEN,S1,S2,B1,A1,GEN"
            coaches = rawLayout.split(",")
            selectedCoach = coaches.firstOrNull() ?: "H1"
            if (stops.size < 2) routeLoadError = "Offline route details are unavailable for this train."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            stops = emptyList()
            routeLoadError = "The offline route database could not be read. You can still check this train on official NTES."
        }
    }

    val displayedCoaches = if (coachReversed) coaches.reversed() else coaches
    val maxKm = stops.lastOrNull()?.distanceKm ?: 0.0
    val scheduledStops = remember(stops) {
        stops.map { stop ->
            TimetableSchedulePoint(
                stationCode = stop.stationCode,
                stationName = stop.stationName,
                arrivalMin = stop.arrivalMin,
                departureMin = stop.departureMin,
                distanceKm = stop.distanceKm,
                stopSequence = stop.stopSeq
            )
        }
    }
    val localToday = remember(clockNowMs) {
        Instant.ofEpochMilli(clockNowMs).atZone(TimetablePositionEstimator.IST).toLocalDate()
    }
    val journeyStartRunOptions = remember(scheduledStops, trainRunDays, localToday) {
        TimetablePositionEstimator.journeyStartRunOptions(
            stops = scheduledStops,
            runDays = trainRunDays,
            today = localToday
        )
    }
    val effectiveJourneyStartDate = journeyStartDate
        ?.takeIf { date -> journeyStartRunOptions.any { it.originDepartureDate == date } }
        ?: journeyStartRunOptions.firstOrNull()?.originDepartureDate
        ?: localToday

    LaunchedEffect(trainNo, effectiveJourneyStartDate, journeyStartDate) {
        if (journeyStartDate != effectiveJourneyStartDate) {
            onJourneyStartDateChange(effectiveJourneyStartDate)
        }
    }

    LaunchedEffect(trainNo, scheduledStops, trainRunDays, effectiveJourneyStartDate) {
        while (true) {
            val now = System.currentTimeMillis()
            clockNowMs = now
            // A timetable row is evaluated against this exact origin departure date.
            // Other concurrent runs of the same train number are separate instances.
            timetableEstimate = if (scheduledStops.size >= 2) {
                TimetablePositionEstimator.estimate(
                    stops = scheduledStops,
                    runDays = trainRunDays,
                    journeyStartDate = effectiveJourneyStartDate,
                    nowMs = now
                )
            } else {
                null
            }
            delay(1_000L)
        }
    }

    LaunchedEffect(
        trainNo, stops, trackingState.trainNo, trackingState.isTracking,
        trackingState.hasCheckedLocalCellCache
    ) {
        communityRoutePosition = null
        // Resolve both local tower stores first. Only then may the screen ask
        // Supabase for a recently shared community position.
        if (!syncClient.isConfigured || trainNo <= 0 || stops.size < 2 ||
            !trackingState.isTracking || trackingState.trainNo != trainNo ||
            !trackingState.hasCheckedLocalCellCache
        ) return@LaunchedEffect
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
            try {
                val latest = syncClient.fetchLatestCrowdsourcedPosition(
                    trainNo = trainNo,
                    sinceMs = System.currentTimeMillis() - COMMUNITY_POSITION_FRESH_MS
                )
                if (latest != null) {
                    val match = HybridLocationMatcher.snapToRoute(
                        latitude = latest.latitude,
                        longitude = latest.longitude,
                        route = route
                    )
                    communityRoutePosition = match?.let {
                        CommunityRoutePosition(
                            distanceKm = it.routeDistanceKm,
                            stationCode = it.nearestStationCode,
                            reportedAtMs = latest.reportedAtMs
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the last recently fetched position until its freshness window expires.
            }
            delay(60_000L)
        }
    }
    val trackingFixAgeMs = clockNowMs - trackingState.lastLiveFixAtMs
    val hasFreshDevicePosition = trackingState.isTracking &&
        trackingState.trainNo == trainNo &&
        trackingState.locationSource in setOf("GPS", "CELL-ID") &&
        trackingState.lastLiveFixAtMs > 0L &&
        trackingFixAgeMs in 0L..DEVICE_FIX_STALE_MS
    val hasFreshCommunityPosition = !hasFreshDevicePosition &&
        communityRoutePosition?.let {
            (clockNowMs - it.reportedAtMs) in 0L..COMMUNITY_POSITION_FRESH_MS
        } == true
    val hasFreshLivePosition = hasFreshDevicePosition
    val liveFixAgeMs = if (hasFreshLivePosition) {
        trackingFixAgeMs.coerceAtLeast(0L)
    } else 0L
    val shortDeadReckoningKm = if (hasFreshLivePosition && trackingState.speedKmh > 0) {
        trackingState.speedKmh * (liveFixAgeMs / 3_600_000.0)
    } else 0.0
    val displayedKm = when {
        hasFreshDevicePosition ->
            trackingState.currentKm + shortDeadReckoningKm
        hasFreshCommunityPosition -> communityRoutePosition?.distanceKm ?: 0.0
        timetableEstimate != null -> timetableEstimate?.distanceKm ?: 0.0
        trackingState.trainNo == trainNo && trackingState.isTracking &&
            trackingState.locationSource == "DEAD-RECKONING" -> trackingState.currentKm
        else -> 0.0
    }.coerceIn(0.0, maxKm.coerceAtLeast(0.0))
    val displayedSource = when {
        hasFreshDevicePosition -> trackingState.locationSource
        hasFreshCommunityPosition -> "COMMUNITY-GPS"
        timetableEstimate != null -> "TIMETABLE"
        trackingState.trainNo == trainNo && trackingState.isTracking &&
            trackingState.locationSource == "DEAD-RECKONING" -> "DEAD-RECKONING"
        else -> "TIMETABLE-NO-RUN"
    }
    val sourceLabel = when (timetableEstimate?.state) {
        TimetableRunState.NOT_SCHEDULED -> "Not scheduled on selected origin date"
        TimetableRunState.NOT_YET_DEPARTED -> "Not yet departed"
        TimetableRunState.ARRIVED -> "Arrived at destination"
        TimetableRunState.IN_PROGRESS, null -> when (displayedSource) {
            "GPS" -> "Live (GPS)"
            "CELL-ID" -> "Live (Cell Tower)"
            "COMMUNITY-GPS" -> context.getString(R.string.community_position)
            "TIMETABLE" -> "Estimated (Timetable)"
            "TIMETABLE-NO-RUN" -> "Timetable · No active run"
            "DEAD-RECKONING" -> "Estimated (Dead Reckoning)"
            else -> displayedSource
        }
    }
    val nearestRouteStationCode = when {
        hasFreshDevicePosition -> trackingState.nearestStationCode
        hasFreshCommunityPosition -> communityRoutePosition?.stationCode
        else -> timetableEstimate?.stationCode
    }
    val activePositionTimestampMs = when {
        hasFreshDevicePosition -> trackingState.lastLiveFixAtMs
        hasFreshCommunityPosition -> communityRoutePosition?.reportedAtMs ?: 0L
        else -> 0L
    }
    val currentStopIndex = stops.indexOfFirst { it.distanceKm >= displayedKm }
        .let { if (it == -1 && stops.isNotEmpty()) stops.lastIndex else it }
    val currentSegmentStartIndex = if (stops.isEmpty()) -1 else
        stops.indexOfLast { it.distanceKm <= displayedKm }.coerceIn(0, (stops.size - 1).coerceAtLeast(0))
    val journeyProgress = remember(stops, currentSegmentStartIndex, displayedKm) {
        JourneyProgressCalculator.calculate(
            stops = stops.map { stop ->
                JourneyProgressStop(
                    arrivalMin = stop.arrivalMin.takeIf { it >= 0 },
                    departureMin = stop.departureMin.takeIf { it >= 0 },
                    distanceKm = stop.distanceKm
                )
            },
            currentStopIndex = currentSegmentStartIndex,
            currentDistanceKm = displayedKm
        )
    }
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
    val upcomingPlatformStop = stops.firstOrNull { it.distanceKm > displayedKm + 0.05 }
    val nextStop = upcomingPlatformStop ?: stops.lastOrNull()
    val distanceToNextStopKm = nextStop?.let { (it.distanceKm - displayedKm).coerceAtLeast(0.0) } ?: 0.0
    val freshnessLabel = if (hasFreshLivePosition || hasFreshCommunityPosition) {
        "Updated ${((clockNowMs - activePositionTimestampMs).coerceAtLeast(0L) / 1000L)}s ago"
    } else if (timetableEstimate != null) {
        "Offline timetable · refreshed now"
    } else {
        "No current position"
    }
    val scheduleVarianceMinutes = if (
        hasFreshLivePosition &&
        timetableEstimate != null &&
        trackingState.speedKmh > 0
    ) {
        val actualKm = trackingState.currentKm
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

    fun startTrackingNow(alarmOverride: DestinationAlarmConfig? = null) {
        onTrackingStartRequested()
        // A stale permission callback or Compose effect must not start tracking after Clear.
        if (ActiveTrainSelectionPreferences(context).readSelection()?.trainNo != trainNo) return
        val target = selectDestinationAlarmStation(alarmStation, stops.lastOrNull())
        val sameActiveTrainSession = trackingState.isTracking && trackingState.trainNo == trainNo
        val shouldArmDestinationAlarm = !sameActiveTrainSession || destinationAlarmArmedForTrain
        val notificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        if (alarmOverride != null && !notificationsAllowed) {
            statusFeedback = "Destination alarm was not started. Allow notifications in Android Settings, then try again."
            return
        }
        val alarm = alarmOverride ?: if (notificationsAllowed && shouldArmDestinationAlarm) target?.let {
            DestinationAlarmConfig(
                trainNo = trainNo,
                stationCode = it.stationCode,
                stationName = it.stationName,
                targetDistanceKm = it.distanceKm,
                mode = alarmMode,
                threshold = alarmThreshold
            )
        } else null
        val intent = TelephonyTrackerService.startIntent(
            context = context,
            trainNo = trainNo,
            maxRouteKm = maxKm,
            alarm = alarm,
            shareLiveStatus = shareLiveStatus
        )
        try {
            ContextCompat.startForegroundService(context, intent)
            statusFeedback = when {
                alarmOverride != null -> "Tracking started and destination alarm armed for ${alarmOverride.stationName}."
                !notificationsAllowed -> "Tracking started without a destination alarm. Allow notifications to arm a background alarm."
                else -> "Hybrid GPS + Cell-ID tracking started. GPS falls back to Cell-ID when unavailable."
            }
        } catch (_: SecurityException) {
            statusFeedback = "Android blocked the location foreground service. Check location permissions and retry."
        } catch (_: IllegalStateException) {
            statusFeedback = "Android cannot start tracking from the current app state. Keep Find Your Train open and retry."
        }
    }

    fun applyAlarmConfigNow(config: DestinationAlarmConfig) {
        if (!locationProvider.hasLocationPermission() &&
            !(trackingState.isTracking && trackingState.trainNo == trainNo)
        ) {
            pendingAlarmConfig = config
            showLocationDisclosure = true
            return
        }
        if (trackingState.isTracking && trackingState.trainNo == trainNo) {
            try {
                context.startService(
                    TelephonyTrackerService.destinationAlarmIntent(
                        context = context,
                        armed = true,
                        alarm = config
                    )
                )
                statusFeedback = "Destination alarm armed for ${config.stationName}."
            } catch (_: SecurityException) {
                statusFeedback = "Android blocked alarm setup. Allow notifications and keep tracking enabled."
            }
        } else {
            startTrackingNow(config)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val requestedAlarm = pendingAlarmConfig
        pendingAlarmConfig = null
        if (requestedAlarm != null) {
            if (granted) {
                applyAlarmConfigNow(requestedAlarm)
            } else {
                statusFeedback = "Destination alarm was not armed. Allow notifications in Android Settings, then try again."
            }
        } else {
            if (!granted) {
                statusFeedback = "Notification permission was denied. Tracking can run, but notification alerts may be hidden."
            }
            startTrackingNow()
        }
    }

    fun requestAlarmNotificationPermission(config: DestinationAlarmConfig) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            pendingAlarmConfig = config
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            applyAlarmConfigNow(config)
        }
    }

    fun armDestinationAlarm(target: StopWithStationRow?) {
        if (target == null) {
            statusFeedback = "Destination alarm is unavailable because this route has no destination."
            return
        }
        alarmStation = target
        val config = DestinationAlarmConfig(
            trainNo = trainNo,
            stationCode = target.stationCode,
            stationName = target.stationName,
            targetDistanceKm = target.distanceKm,
            mode = alarmMode,
            threshold = alarmThreshold
        )
        if (!locationProvider.hasLocationPermission() &&
            !(trackingState.isTracking && trackingState.trainNo == trainNo)
        ) {
            pendingAlarmConfig = config
            showLocationDisclosure = true
        } else {
            requestAlarmNotificationPermission(config)
        }
    }

    fun requestNotificationPermissionThenStart() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startTrackingNow()
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (locationProvider.hasLocationPermission()) {
            val requestedAlarm = pendingAlarmConfig
            if (requestedAlarm != null) {
                requestAlarmNotificationPermission(requestedAlarm)
            } else {
                requestNotificationPermissionThenStart()
            }
        } else {
            pendingAlarmConfig = null
            statusFeedback = "Location permission denied. Device-based GPS and Cell-ID matching are unavailable; offline timetable estimates can still be shown."
        }
    }

    // Entering a train's live screen follows the selected train with an active location
    // foreground service. Ask for notification permission before starting that service.
    LaunchedEffect(
        trainNo,
        stops.size,
        trackingState.trainNo,
        trackingState.isTracking,
        autoStartSuppressed
    ) {
        if (!autoStartSuppressed && trainNo > 0 && stops.isNotEmpty() &&
            trackingState.trainNo != trainNo && autoStartAttemptedTrainNo != trainNo
        ) {
            autoStartAttemptedTrainNo = trainNo
            if (locationProvider.hasLocationPermission()) {
                requestNotificationPermissionThenStart()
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
                    Surface(
                        color = RailBlue,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "${trainNo.toString().padStart(5, '0')} - $trainName",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                    Text(
                        "Journey start date · selected origin run",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (journeyStartRunOptions.isEmpty()) {
                            Text(
                                "No active origin departures match this train's days-of-run schedule.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            journeyStartRunOptions.forEach { option ->
                                FilterChip(
                                    selected = option.originDepartureDate == effectiveJourneyStartDate,
                                    onClick = { onJourneyStartDateChange(option.originDepartureDate) },
                                    label = { Text(option.label, maxLines = 1) }
                                )
                            }
                        }
                    }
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
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when (timetableEstimate?.state) {
                            TimetableRunState.NOT_SCHEDULED ->
                                "This train does not run on $effectiveJourneyStartDate according to its days-of-run schedule."
                            TimetableRunState.NOT_YET_DEPARTED ->
                                "Not yet departed from ${stops.firstOrNull()?.stationCode ?: "origin"} · ${timetableEstimate?.minutesRemaining ?: 0} min until origin departure."
                            TimetableRunState.ARRIVED ->
                                "Arrived at ${stops.lastOrNull()?.stationCode ?: "destination"} · this run started on $effectiveJourneyStartDate."
                            TimetableRunState.IN_PROGRESS ->
                                "Offline position for the run that departed its origin on $effectiveJourneyStartDate (IST)."
                            null -> if (hasFreshDevicePosition) {
                                "Direction: ${trackingState.direction.name.lowercase()} · Confidence: ${trackingState.confidenceLabel} · ${trackingState.recentPings.size}/5 cells buffered"
                            } else if (displayedSource == "DEAD-RECKONING") {
                                "Position extrapolated from the last local fix."
                            } else {
                                "No current schedule position is available."
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (stops.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.journey_progress_summary,
                                    journeyProgress.progressPercent,
                                    journeyProgress.completedStops,
                                    journeyProgress.totalStops,
                                    journeyProgress.dayNumber
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(50)
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(journeyProgress.progressPercent / 100f)
                                        .height(6.dp)
                                        .background(
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(50)
                                        )
                                )
                            }
                            journeyProgress.totalRouteDistanceKm?.let { distance ->
                                Text(
                                    text = stringResource(R.string.journey_progress_distance, distance),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = { scope.launch { timelineListState.animateScrollToItem(0) } },
                            label = { Text("Today ▾") }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { scope.launch { timelineListState.animateScrollToItem(0) } },
                            label = { Text("Alarm") }
                        )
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
                            selected = shareLiveStatus,
                            onClick = {
                                if (shareLiveStatus) {
                                    shareLiveStatus = false
                                    if (trackingState.isTracking && trackingState.trainNo == trainNo) {
                                        context.startService(
                                            Intent(context, TelephonyTrackerService::class.java).apply {
                                                action = TelephonyTrackerService.ACTION_SET_SHARE_LIVE_STATUS
                                                putExtra(TelephonyTrackerService.EXTRA_SHARE_LIVE_STATUS, false)
                                            }
                                        )
                                    }
                                } else {
                                    showShareLiveStatusConsent = true
                                }
                            },
                            label = { Text("Share") }
                        )
                    }
                    if (stops.isNotEmpty()) {
                        val origin = stops.first()
                        val destination = stops.last()
                        Surface(
                            color = RailBlueSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Departure", style = MaterialTheme.typography.labelSmall, color = RailBlue)
                                    Text(
                                        origin.departureMin.takeIf { it >= 0 }?.let(PlatformConsensus::formatMinutes) ?: "--:--",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = RailBlue
                                    )
                                    Text(origin.stationCode, style = MaterialTheme.typography.labelSmall, color = RailBlue)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "Day ${journeyProgress.dayNumber} · ${LocalDate.now(TimetablePositionEstimator.IST).format(DateTimeFormatter.ofPattern("dd MMM", Locale.getDefault()))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RailBlue
                                    )
                                    Text("Arrival | Departure", style = MaterialTheme.typography.labelSmall, color = RailBlue)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("Arrival", style = MaterialTheme.typography.labelSmall, color = RailBlue)
                                    Text(
                                        destination.arrivalMin.takeIf { it >= 0 }?.let(PlatformConsensus::formatMinutes) ?: "--:--",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = RailBlue
                                    )
                                    Text(destination.stationCode, style = MaterialTheme.typography.labelSmall, color = RailBlue)
                                }
                            }
                        }
                    }
                    Surface(
                        color = if (scheduleVarianceMinutes != null && scheduleVarianceMinutes > 3) {
                            SignalRed.copy(alpha = 0.12f)
                        } else {
                            SignalGreen.copy(alpha = 0.12f)
                        },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = delayLabel,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (scheduleVarianceMinutes != null && scheduleVarianceMinutes > 3) {
                                SignalRed
                            } else SignalGreen
                        )
                    }
                    if (trackingState.isTracking &&
                        trackingState.trainNo == trainNo &&
                        trackingState.etaPredictions.isNotEmpty()
                    ) {
                        val elapsedEtaMinutes = if (trackingState.etaCalculatedAtMs > 0L) {
                            ((clockNowMs - trackingState.etaCalculatedAtMs).coerceAtLeast(0L) / 60_000L).toInt()
                        } else 0
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "Dynamic station ETAs · calculated on this device",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                trackingState.etaPredictions.take(3).forEach { prediction ->
                                    val minutesRemaining = (
                                        prediction.etaMinutesFromNow - elapsedEtaMinutes
                                        ).coerceAtLeast(0)
                                    val projectedDelayLabel = when {
                                        prediction.projectedDelayMinutes > 3 ->
                                            "+${prediction.projectedDelayMinutes}m delay"
                                        prediction.projectedDelayMinutes < -3 ->
                                            "${-prediction.projectedDelayMinutes}m early"
                                        else -> "on time"
                                    }
                                    Text(
                                        text = "${prediction.stationName} (${prediction.stationCode}) · ~${minutesRemaining} min · $projectedDelayLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (showRouteMap) {
                        TrainRouteMap(stops = stops, currentKm = displayedKm, delayLabel = delayLabel, context = context)
                    } else if (stops.isEmpty()) {
                        Text(
                            routeLoadError ?: "Loading route details…",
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

                    val startButton = trackingStartButtonPresentation(trackingState.isTracking)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val hasLocationPermission = locationProvider.hasLocationPermission()
                                if (hasLocationPermission) requestNotificationPermissionThenStart()
                                else showLocationDisclosure = true
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = when (startButton.tone) {
                                    TrackingStartButtonTone.ACTIVE -> RailBlue
                                    TrackingStartButtonTone.READY -> SignalGreen
                                },
                                contentColor = Color.White
                            )
                        ) { Text(startButton.label) }
                        OutlinedButton(
                            onClick = {
                                shareLiveStatus = false
                                val stopIntent = Intent(context, TelephonyTrackerService::class.java).apply {
                                    action = TelephonyTrackerService.ACTION_STOP
                                }
                                runCatching { context.startService(stopIntent) }
                                    .onSuccess { statusFeedback = "Tracking stopped and live sharing disabled." }
                                    .onFailure { statusFeedback = "Android could not stop tracking. Keep the app open and retry." }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Stop") }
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
                                            putExtra(TelephonyTrackerService.EXTRA_TRAIN_NO, trainNo)
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_KM, nextStop.distanceKm)
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_STATION_CODE, nextStop.stationCode)
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_EVENT_TYPE, "ARRIVED")
                                        }
                                    )
                                    statusFeedback = "Reported arrived at ${nextStop.stationCode}."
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
                                            putExtra(TelephonyTrackerService.EXTRA_TRAIN_NO, trainNo)
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_KM, currentStop.distanceKm + 0.5)
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_STATION_CODE, currentStop.stationCode)
                                            putExtra(TelephonyTrackerService.EXTRA_MANUAL_EVENT_TYPE, "DEPARTED")
                                        }
                                    )
                                    statusFeedback = "Reported departed from ${currentStop.stationCode}."
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Departed")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = context.getString(R.string.share_live_status),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = context.getString(R.string.share_live_status_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = shareLiveStatus,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    showShareLiveStatusConsent = true
                                } else {
                                    shareLiveStatus = false
                                    if (trackingState.isTracking && trackingState.trainNo == trainNo) {
                                        context.startService(
                                            Intent(context, TelephonyTrackerService::class.java).apply {
                                                action = TelephonyTrackerService.ACTION_SET_SHARE_LIVE_STATUS
                                                putExtra(TelephonyTrackerService.EXTRA_SHARE_LIVE_STATUS, false)
                                            }
                                        )
                                    }
                                    statusFeedback = "Live status sharing is off."
                                }
                            }
                        )
                    }

                    if (alarmPermissionBanners.showBatteryOptimizationBanner) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Improve background alarm reliability",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Battery optimization may restrict tracking on some phones. Review the system exemption setting.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                TextButton(onClick = {
                                    val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    try {
                                        context.startActivity(request)
                                    } catch (_: Exception) {
                                        val settingsIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        try {
                                            context.startActivity(settingsIntent)
                                        } catch (_: Exception) {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                    data = Uri.parse("package:${context.packageName}")
                                                }
                                            )
                                        }
                                    }
                                }) {
                                    Text("Review")
                                }
                            }
                        }
                    }

                    if (alarmPermissionBanners.showFullScreenIntentBanner) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Allow alarm screen on lock screen",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Android 14+ requires special access for full-screen alarm notifications. Without it, the alarm still rings but may appear only as a notification.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                TextButton(onClick = {
                                    val request = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    try {
                                        context.startActivity(request)
                                    } catch (_: Exception) {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.parse("package:${context.packageName}")
                                            }
                                        )
                                    }
                                }) {
                                    Text("Allow")
                                }
                            }
                        }
                    }

                    Text(
                        "When",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = alarmMode == AlarmMode.DISTANCE_KM,
                            onClick = {
                                alarmMode = AlarmMode.DISTANCE_KM
                                alarmThreshold = 15
                            },
                            label = { Text("Distance") }
                        )
                        FilterChip(
                            selected = alarmMode == AlarmMode.TIME_MIN,
                            onClick = {
                                alarmMode = AlarmMode.TIME_MIN
                                alarmThreshold = 20
                            },
                            label = { Text("Time") }
                        )
                    }
                    Text(
                        if (alarmMode == AlarmMode.DISTANCE_KM) "$alarmThreshold km before station"
                        else "$alarmThreshold minutes before station",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = alarmThreshold.toFloat(),
                        onValueChange = { alarmThreshold = it.roundToInt() },
                        valueRange = if (alarmMode == AlarmMode.DISTANCE_KM) 5f..50f else 5f..60f,
                        steps = if (alarmMode == AlarmMode.DISTANCE_KM) 8 else 10
                    )
                    Text(
                        "Where",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        stops.forEach { stop ->
                            FilterChip(
                                selected = destinationAlarmUiStationCode == stop.stationCode,
                                onClick = {
                                    if (destinationAlarmArmedForTrain) {
                                        armDestinationAlarm(stop)
                                    } else {
                                        alarmStation = stop
                                    }
                                },
                                label = { Text(stop.stationCode) }
                            )
                        }
                    }
                    if (stops.isEmpty()) {
                        Text(
                            "Choose Alarm Station",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalRed
                        )
                    } else {
                        Text(
                            "Alarm station: $destinationAlarmUiStationName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Destination alarm",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (destinationAlarmArmedForTrain) {
                                    "Armed for $destinationAlarmUiStationName"
                                } else {
                                    "Disarmed"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = destinationAlarmArmedForTrain,
                            enabled = stops.isNotEmpty(),
                            onCheckedChange = { armed ->
                                if (armed) {
                                    val target = selectDestinationAlarmStation(alarmStation, stops.lastOrNull())
                                    armDestinationAlarm(target)
                                } else if (trackingState.isTracking && trackingState.trainNo == trainNo) {
                                    context.startService(
                                        TelephonyTrackerService.destinationAlarmIntent(
                                            context = context,
                                            armed = false
                                        )
                                    )
                                    statusFeedback = "Destination alarm disarmed."
                                }
                            }
                        )
                    }

                    Button(
                        onClick = {
                            val selectedTarget = stops.firstOrNull {
                                it.stationCode == destinationAlarmUiStationCode
                            }
                            val target = selectDestinationAlarmStation(selectedTarget, stops.lastOrNull())
                            if (target == null) {
                                Toast.makeText(context, "Choose Alarm Station", Toast.LENGTH_SHORT).show()
                                statusFeedback = "Choose Alarm Station before setting a destination alarm."
                            } else {
                                armDestinationAlarm(target)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Text(destinationAlarmActionLabel(destinationAlarmArmedForTrain))
                    }

                    Text(
                        text = "Live GPS and Cell-ID matching stay on this device. Active train identity is not uploaded.",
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
                        displayedCoaches.forEachIndexed { index, coach ->
                            val isEng = coach == "ENG"
                            val isSelected = selectedCoach == coach
                            Surface(
                                color = when {
                                    isSelected -> RailBlue
                                    isEng -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable { selectedCoach = coach }
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = (index + 1).toString(),
                                        color = if (isSelected || isEng) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Text(
                                        text = coach,
                                        color = if (isSelected || isEng) Color.White else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "$selectedCoach · ${if (selectedCoach == "H1") "First Class AC" else "Coach position"}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = RailBlue
                    )
                    Surface(
                        color = SignalRed,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "WARNING! Coach position may not be accurate and can change with railway operations.",
                            modifier = Modifier.padding(10.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Cabin-A", "Cabin-B", "Cabin-C", "Cabin-D").chunked(2).forEach { rowCabins ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowCabins.forEach { cabin ->
                                    Surface(
                                        color = RailBlueSoft,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(cabin, color = RailBlue, fontWeight = FontWeight.Bold)
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Text("LOWER", color = RailBlue, style = MaterialTheme.typography.labelSmall)
                                                Text("·", color = RailBlue)
                                                Text("UPPER", color = RailBlue, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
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
            val halt = StopHaltCalculator.calculate(
                arrivalTime = stop.arrivalMin.takeIf { it >= 0 }?.let(PlatformConsensus::formatMinutes),
                departureTime = stop.departureMin.takeIf { it >= 0 }?.let(PlatformConsensus::formatMinutes),
                isOrigin = stopIndex == 0,
                isTerminus = stopIndex == stops.lastIndex
            )
            val haltLabel = when (halt?.type) {
                StopHaltType.ORIGIN -> context.getString(R.string.stop_halt_origin)
                StopHaltType.TERMINUS -> context.getString(R.string.stop_halt_terminus)
                StopHaltType.PASS_THROUGH -> context.getString(R.string.stop_halt_pass_through)
                StopHaltType.HALT -> context.getString(
                    R.string.stop_halt_duration,
                    halt?.durationMinutes ?: 0
                )
                null -> null
            }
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
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier.width(34.dp).fillMaxHeight()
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
                        if (haltLabel != null) {
                            val haltColor = when (halt?.type) {
                                StopHaltType.ORIGIN -> MaterialTheme.colorScheme.primaryContainer
                                StopHaltType.TERMINUS -> MaterialTheme.colorScheme.tertiaryContainer
                                StopHaltType.PASS_THROUGH -> MaterialTheme.colorScheme.surfaceVariant
                                StopHaltType.HALT -> MaterialTheme.colorScheme.secondaryContainer
                                null -> MaterialTheme.colorScheme.surfaceVariant
                            }
                            Surface(
                                color = haltColor,
                                shape = RoundedCornerShape(50.dp)
                            ) {
                                Text(
                                    text = haltLabel,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Text(
                            text = "Day ${dayOffset + 1} – $dateLabel · ${stop.distanceKm.toInt()} km",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (trust.label.isNotBlank()) {
                                Text(
                                    text = trust.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (trust.isVerifiedRecent) SignalGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilterChip(
                                selected = false,
                                onClick = { pickerTarget = stop },
                                label = { Text(platformChipLabel(resolvePlatformValue(stop.platformNo, stop.platformHint))) }
                            )
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        Text(
                            text = PlatformConsensus.formatMinutes(stop.arrivalMin),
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
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FloatingActionButton(
                onClick = { showRouteMap = !showRouteMap },
                modifier = Modifier.size(46.dp),
                shape = CircleShape,
                containerColor = RailBlue,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Map, contentDescription = "Open route map")
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "${distanceToNextStopKm.roundToInt()} km to ${nextStop?.stationName ?: "destination"}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = RailBlue
                )
                Text(
                    freshnessLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    scope.launch {
                        runCatching {
                            stops = timetablePatchOverlay.applyTo(
                                trainNo,
                                timetableDb.dao().getScheduleWithPlatforms(trainNo)
                            )
                            statusFeedback = "Bundled offline timetable refreshed."
                        }.onFailure {
                            statusFeedback = "The bundled offline timetable could not be refreshed."
                        }
                    }
                },
                modifier = Modifier
                    .size(46.dp)
                    .background(RailBlue, CircleShape)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh offline schedule", tint = Color.White)
            }
        }
    }
    }

    LaunchedEffect(
        trainNo,
        pickerTarget?.stationCode,
        syncClient.isConfigured
    ) {
        val target = pickerTarget ?: return@LaunchedEffect
        platformPickerMessage = null
        if (!syncClient.isConfigured) return@LaunchedEffect
        refreshPlatformConsensus(target, showLoadError = true)
    }

    // Check the next active station while this train is being tracked. The
    // aggregate RPC supplies grouped counts only; no report identity is read.
    LaunchedEffect(
        trainNo,
        upcomingPlatformStop?.stationCode,
        trackingState.trainNo,
        trackingState.isTracking,
        trackingState.hasCheckedLocalCellCache,
        pickerTarget?.stationCode,
        syncClient.isConfigured
    ) {
        val target = upcomingPlatformStop ?: return@LaunchedEffect
        if (!syncClient.isConfigured ||
            !trackingState.isTracking ||
            trackingState.trainNo != trainNo ||
            !trackingState.hasCheckedLocalCellCache ||
            pickerTarget?.stationCode == target.stationCode
        ) return@LaunchedEffect

        while (true) {
            refreshPlatformConsensus(target, showLoadError = false)
            delay(PLATFORM_CONSENSUS_REFRESH_MS)
        }
    }

    pickerTarget?.let { target ->
        val stationPrefix = "$trainNo:${target.stationCode}:"
        PlatformPickerSheet(
            stationCode = target.stationCode,
            stationName = target.stationName,
            currentPlatform = resolvePlatformValue(target.platformNo, target.platformHint),
            coachReversed = coachReversed,
            onToggleCoachReverse = { coachReversed = !coachReversed },
            pendingReportCounts = pendingReports
                .filterKeys { it.startsWith(stationPrefix) }
                .mapKeys { it.key.removePrefix(stationPrefix) },
            isSubmitting = isPlatformSubmitting,
            statusMessage = platformPickerMessage,
            onSelectPlatform = { pf ->
                if (!isPlatformSubmitting) {
                    scope.launch {
                        isPlatformSubmitting = true
                        platformPickerMessage = null
                        try {
                            val existing = timetableDb.dao().getPlatformData(trainNo, target.stationCode)
                            val reportKey = "$trainNo:${target.stationCode}:$pf"
                            if (syncClient.isConfigured) {
                                val result = syncClient.submitPlatformReport(
                                    trainNo = trainNo,
                                    stationCode = target.stationCode,
                                    platformNo = pf,
                                    anonymousSessionHash = syncClient.dailyReporterHash(context)
                                )
                                if (result == null) {
                                    platformPickerMessage = "Platform report could not be submitted. No local consensus change was made."
                                } else if (result.promoted) {
                                    pendingReports = pendingReports - reportKey
                                    timetableDb.dao().upsertPlatformData(
                                        PlatformDataEntity(
                                            trainNo = trainNo,
                                            stationCode = target.stationCode,
                                            platformNo = result.platformNo,
                                            source = "USER_CONFIRMED",
                                            confidenceCount = result.count,
                                            lastVerifiedAt = System.currentTimeMillis()
                                        )
                                    )
                                    stops = timetablePatchOverlay.applyTo(trainNo, timetableDb.dao().getScheduleWithPlatforms(trainNo))
                                    statusFeedback = "Community verified PF ${result.platformNo} for ${target.stationCode} (${result.count} reports)."
                                    pickerTarget = null
                                } else {
                                    pendingReports = pendingReports + (reportKey to result.count)
                                    statusFeedback = "Platform report received: ${result.count}/${PlatformConsensus.CONSENSUS_THRESHOLD} matching reports."
                                }
                            } else {
                                val priorPending = pendingReports[reportKey] ?: 0
                                val decision = PlatformConsensus.applyReport(
                                    currentPlatformNo = resolvePlatformValue(existing?.platformNo, target.platformHint),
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
                                    stops = timetablePatchOverlay.applyTo(trainNo, timetableDb.dao().getScheduleWithPlatforms(trainNo))
                                    statusFeedback = "Saved PF ${decision.platformNo} locally for ${target.stationCode}."
                                } else {
                                    val nextCount = priorPending + 1
                                    pendingReports = pendingReports + (reportKey to nextCount)
                                    statusFeedback = "Local-only platform suggestion: $nextCount/${PlatformConsensus.CONSENSUS_THRESHOLD}."
                                }
                                pickerTarget = null
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            platformPickerMessage = "The platform report could not be saved. Please retry."
                        } finally {
                            isPlatformSubmitting = false
                        }
                    }
                }
            },
            onDismiss = { pickerTarget = null }
        )
    }

    if (showShareLiveStatusConsent) {
        AlertDialog(
            onDismissRequest = { showShareLiveStatusConsent = false },
            title = { Text(context.getString(R.string.share_live_status_consent_title)) },
            text = { Text(context.getString(R.string.share_live_status_consent_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showShareLiveStatusConsent = false
                    shareLiveStatus = true
                    if (trackingState.isTracking && trackingState.trainNo == trainNo) {
                        context.startService(
                            Intent(context, TelephonyTrackerService::class.java).apply {
                                action = TelephonyTrackerService.ACTION_SET_SHARE_LIVE_STATUS
                                putExtra(TelephonyTrackerService.EXTRA_SHARE_LIVE_STATUS, true)
                            }
                        )
                    }
                    statusFeedback = "Live status sharing is enabled for this tracking session."
                }) {
                    Text(context.getString(R.string.share_live_status_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = { showShareLiveStatusConsent = false }) {
                    Text(context.getString(R.string.share_live_status_cancel))
                }
            }
        )
    }

    if (showLocationDisclosure) {
        AlertDialog(
            onDismissRequest = { showLocationDisclosure = false },
            title = { Text("Enable location for hybrid tracking?") },
            text = {
                Text(
                    "Find Your Train first tries on-device GPS, then local Cell-ID matching against towers.db. " +
                        "If neither is fresh it uses the offline IST timetable. " +
                        "After you start tracking, the active location foreground service can continue in the background while you are on a train, including when you switch apps or lock the screen, until you tap Stop in the app or the ongoing tracking notification. " +
                        "Android may also ask for Phone permission solely for Cell-ID updates; call state and phone numbers are not read. " +
                        "Saved PNRs and saved trains stay on this device. Live train/cell data is shared only when you separately enable Share live status."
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
                    pendingAlarmConfig = null
                }) { Text("Not now") }
            }
        )
    }
}
