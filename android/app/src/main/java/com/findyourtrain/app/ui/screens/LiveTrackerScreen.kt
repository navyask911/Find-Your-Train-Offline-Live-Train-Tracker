package com.findyourtrain.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.findyourtrain.app.data.timetable.PlatformDataEntity
import com.findyourtrain.app.data.timetable.StopWithStationRow
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.ui.components.PlatformPickerSheet
import com.findyourtrain.app.ui.theme.RailBlue
import com.findyourtrain.app.ui.theme.SignalGreen
import kotlinx.coroutines.launch

@Composable
fun LiveTrackerScreen(
    trainNo: Int,
    timetableDb: TimetableDatabase
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locationProvider = remember(context) { DeviceLocationProvider(context) }
    var showLocationDisclosure by remember { mutableStateOf(false) }
    val trackingState by TelephonyTrackerService.state.collectAsState()

    var stops by remember { mutableStateOf<List<StopWithStationRow>>(emptyList()) }
    var coaches by remember { mutableStateOf<List<String>>(emptyList()) }
    var coachReversed by remember { mutableStateOf(false) }
    var shareLiveStatus by remember { mutableStateOf(false) }
    var alarmMode by remember { mutableStateOf(AlarmMode.DISTANCE_KM) }
    var alarmThreshold by remember { mutableStateOf(15) }
    var pickerTarget by remember { mutableStateOf<StopWithStationRow?>(null) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }
    val syncClient = remember { SupabaseSyncClient() }
    val sessionHash = remember { UUID.randomUUID().toString().replace("-", "").take(16) }
    var pendingReports by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    LaunchedEffect(trainNo) {
        stops = timetableDb.dao().getScheduleWithPlatforms(trainNo)
        val rawLayout = timetableDb.dao().getCoachLayout(trainNo)?.composition
            ?: "ENG,GEN,S1,S2,B1,A1,GEN"
        coaches = rawLayout.split(",")
    }

    val displayedCoaches = if (coachReversed) coaches.reversed() else coaches
    val maxKm = stops.lastOrNull()?.distanceKm ?: 0.0

    fun startTrackingNow() {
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
            shareLiveStatus = shareLiveStatus
        )
        ContextCompat.startForegroundService(context, intent)
        statusFeedback = "Hybrid GPS + Cell-ID tracking started. GPS falls back to Cell-ID when unavailable."
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.any { it }) {
            startTrackingNow()
        } else {
            statusFeedback = "Location permission denied. Device-based GPS and Cell-ID matching are unavailable; saved PNRs remain local."
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        text = "Train ${trainNo.toString().padStart(5, '0')} · ${trackingState.locationSource}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    trackingState.nearestStationCode?.let { stationCode ->
                        Text(
                            text = "Nearest route station: $stationCode",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = String.format("%.1f / %.1f km · %d km/h", trackingState.currentKm, maxKm, trackingState.speedKmh),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Direction: ${trackingState.direction.name.lowercase()} · Confidence: ${trackingState.confidenceLabel} · ${trackingState.recentPings.size}/5 cells buffered",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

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
                                val nextStop = stops.firstOrNull { it.distanceKm >= trackingState.currentKm } ?: stops.lastOrNull()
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
                                val currentStop = stops.lastOrNull { it.distanceKm <= trackingState.currentKm } ?: stops.firstOrNull()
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

                    // Opt-in Live Status Sharing ("I am on this train")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "I'm on this train (Share live status)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "When enabled, train_pings may include optional GPS coordinates. Saved PNRs stay on-device.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = shareLiveStatus,
                            onCheckedChange = { enabled ->
                                shareLiveStatus = enabled
                                if (trackingState.isTracking) {
                                    context.startService(
                                        Intent(context, TelephonyTrackerService::class.java).apply {
                                            action = TelephonyTrackerService.ACTION_UPDATE_SHARING
                                            putExtra(TelephonyTrackerService.EXTRA_SHARE_LIVE_STATUS, enabled)
                                        }
                                    )
                                }
                            }
                        )
                    }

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
                }
            }
        }

        // Station Corridor Timeline with Green/Grey Trust Badges
        items(stops, key = { it.stopSeq }) { stop ->
            val passed = trackingState.currentKm >= stop.distanceKm
            val trust = PlatformConsensus.evaluateBadge(
                platformNo = stop.platformNo,
                fallbackHint = stop.platformHint,
                source = stop.platformSource,
                confidenceCount = stop.confidenceCount,
                lastVerifiedAt = stop.lastVerifiedAt
            )
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .background(
                                    color = if (passed) RailBlue else Color(0xFFCBD5E1),
                                    shape = CircleShape
                                )
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${stop.stationName} (${stop.stationCode})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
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
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = PlatformConsensus.formatMinutes(stop.arrivalMin),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${stop.distanceKm} km",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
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
            onDismissRequest = { showLocationDisclosure = false },
            title = { Text("Enable location for hybrid tracking?") },
            text = {
                Text(
                    "Find Your Train uses GPS or approximate network location on-device to snap your position to nearby stations and route segments. " +
                        "If GPS is unavailable, Cell-ID matching is used. Coordinates are uploaded only when you enable Share live status."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLocationDisclosure = false
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showLocationDisclosure = false }) { Text("Not now") }
            }
        )
    }
}
