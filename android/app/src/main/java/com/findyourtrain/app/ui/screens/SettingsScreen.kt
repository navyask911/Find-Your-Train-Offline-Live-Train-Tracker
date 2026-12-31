package com.findyourtrain.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.withContext
import com.findyourtrain.app.data.user.UserDataDatabase
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.findyourtrain.app.core.enrichment.UnknownTrainEnrichmentPreferences
import com.findyourtrain.app.core.enrichment.UnknownTrainEnrichmentScheduler
import com.findyourtrain.app.core.sync.PingSyncMode
import com.findyourtrain.app.core.tracking.TelephonyTrackerService
import com.findyourtrain.app.core.tracking.TrackingDiagnosticsFormatter
import com.findyourtrain.app.core.tracking.TrackingDiagnosticsSnapshot
import com.findyourtrain.app.core.work.PingSyncScheduler
import com.findyourtrain.app.data.pings.TrainPingDatabase
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.findyourtrain.app.R
import com.findyourtrain.app.core.util.LocaleHelper
import com.findyourtrain.app.core.util.UserSettingsData
import com.findyourtrain.app.ui.theme.SignalGreen
import com.findyourtrain.app.ui.theme.RailBlue
import com.findyourtrain.app.ui.theme.RailCanvas
import com.findyourtrain.app.ui.theme.ThemeMode

internal const val PRIVACY_POLICY_URL = "https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/blob/main/PRIVACY_POLICY.md"

private data class AlarmPreset(val label: String, val mode: String, val threshold: Int)

private val ALARM_PRESETS = listOf(
    AlarmPreset("5 km", "DISTANCE", 5),
    AlarmPreset("10 km", "DISTANCE", 10),
    AlarmPreset("15 km", "DISTANCE", 15),
    AlarmPreset("10 min", "TIME", 10),
    AlarmPreset("20 min", "TIME", 20)
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    settings: UserSettingsData,
    onSettingsChange: (UserSettingsData) -> Unit,
    onClearRecentSearches: () -> Unit,
    onClearPnrHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    var localeMenuExpanded by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val learnedTowerDao = remember(context) { UserDataDatabase.getInstance(context).dao() }
    val unknownTrainEnrichmentPreferences = remember(context) {
        UnknownTrainEnrichmentPreferences(context)
    }
    var unknownTrainEnrichmentOptedIn by remember(context) {
        mutableStateOf(unknownTrainEnrichmentPreferences.isOptedIn())
    }
    var learnedTowerCount by remember { mutableStateOf(0) }
    var lastLearnedTowerAt by remember { mutableStateOf<Long?>(null) }
    var learnedTowerFeedback by remember { mutableStateOf<String?>(null) }
    var diagnosticsCopyFeedback by remember { mutableStateOf<String?>(null) }
    val trackingState by TelephonyTrackerService.state.collectAsState()
    val diagnosticsSnapshot = remember(trackingState, settings.insideTrainEnabled, learnedTowerCount) {
        TrackingDiagnosticsSnapshot(
            activeMatchSource = trackingState.activeMatchSource,
            insideTrainGpsGateEnabled = settings.insideTrainEnabled,
            smoothedHandoffSpeedKmh = trackingState.smoothedHandoffSpeedKmh,
            lastCorridorCheck = trackingState.lastCorridorCheckStatus,
            learnedTowerCount = learnedTowerCount
        )
    }

    fun refreshLearnedTowerSummary() {
        scope.launch {
            val summary = withContext(Dispatchers.IO) {
                learnedTowerDao.getLearnedTowerCount() to learnedTowerDao.getLastLearnedTowerTimestamp()
            }
            learnedTowerCount = summary.first
            lastLearnedTowerAt = summary.second
        }
    }

    LaunchedEffect(Unit) { refreshLearnedTowerSummary() }

    val learnedTowerExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val exported = withContext(Dispatchers.IO) {
                    runCatching {
                        val rows = learnedTowerDao.getAllLearnedTowers()
                        val output = context.contentResolver.openOutputStream(uri)
                            ?: error("Could not open the selected export destination.")
                        output.bufferedWriter(Charsets.UTF_8).use { writer ->
                            writer.appendLine("id,cell_id,lac,mnc,mcc,lat,lon,accuracy_m,first_seen_ms,last_seen_ms,seen_count")
                            rows.forEach { tower ->
                                writer.appendLine(
                                    listOf(
                                        tower.id,
                                        tower.cellId,
                                        tower.lac,
                                        tower.mnc,
                                        tower.mcc,
                                        tower.latitude?.toString().orEmpty(),
                                        tower.longitude?.toString().orEmpty(),
                                        tower.accuracyMeters?.toString().orEmpty(),
                                        tower.firstSeenMs,
                                        tower.lastSeenMs,
                                        tower.seenCount
                                    ).joinToString(",")
                                )
                            }
                        }
                    }.isSuccess
                }
                learnedTowerFeedback = if (exported) {
                    context.getString(R.string.learned_towers_exported)
                } else {
                    context.getString(R.string.learned_towers_export_failed)
                }
            }
        }
    }

    val selectedLocale = LocaleHelper.SUPPORTED_LOCALES
        .firstOrNull { it.code == settings.localeCode }
        ?: LocaleHelper.SUPPORTED_LOCALES.first()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(16.dp),
            color = RailCanvas,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Classic railway blue Settings header.
                Surface(
                    color = RailBlue,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = stringResource(R.string.settings_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }

                HorizontalDivider()

                // 22-Language Selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.language_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    ExposedDropdownMenuBox(
                        expanded = localeMenuExpanded,
                        onExpandedChange = { localeMenuExpanded = !localeMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = "${selectedLocale.nativeName} (${selectedLocale.englishName})",
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = localeMenuExpanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor()
                        )
                        ExposedDropdownMenu(
                            expanded = localeMenuExpanded,
                            onDismissRequest = { localeMenuExpanded = false }
                        ) {
                            LocaleHelper.SUPPORTED_LOCALES.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${option.nativeName} — ${option.englishName}${if (option.isRtl) " (RTL)" else ""}")
                                    },
                                    onClick = {
                                        localeMenuExpanded = false
                                        onSettingsChange(settings.copy(localeCode = option.code))
                                        LocaleHelper.applyLocale(option.code)
                                    }
                                )
                            }
                        }
                    }

                    if (selectedLocale.isRtl) {
                        Text(
                            text = stringResource(R.string.rtl_notice),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Theme Selector (System / Light / OLED Dark)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.theme_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val options = listOf(
                            Triple(ThemeMode.SYSTEM, stringResource(R.string.theme_system), Icons.Default.SettingsBrightness),
                            Triple(ThemeMode.LIGHT, stringResource(R.string.theme_light), Icons.Default.LightMode),
                            Triple(ThemeMode.OLED, stringResource(R.string.theme_oled), Icons.Default.DarkMode)
                        )
                        options.forEach { (mode, label, icon) ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onSettingsChange(settings.copy(themeMode = mode)) },
                                label = { Text(label, maxLines = 1) },
                                leadingIcon = { Icon(icon, contentDescription = null) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // GPS is opt-in only while the rider is physically aboard a train.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.inside_train_label),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.inside_train_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = SignalGreen,
                                checkedBorderColor = SignalGreen
                            ),
                            checked = settings.insideTrainEnabled,
                            onCheckedChange = { enabled ->
                                onSettingsChange(settings.copy(insideTrainEnabled = enabled, autoLearnTowers = enabled))
                            }
                        )
                    }
                }

                // Learned cell towers stay exclusively in user_data.db on this device.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.learned_towers_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.learned_towers_count, learnedTowerCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(
                            R.string.learned_towers_last_learned,
                            lastLearnedTowerAt?.let {
                                DateFormat.getDateTimeInstance().format(Date(it))
                            } ?: stringResource(R.string.learned_towers_never)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.auto_learn_towers_label),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.auto_learn_towers_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = SignalGreen,
                                checkedBorderColor = SignalGreen
                            ),
                            checked = settings.autoLearnTowers && settings.insideTrainEnabled,
                            enabled = settings.insideTrainEnabled,
                            onCheckedChange = { enabled ->
                                onSettingsChange(settings.copy(autoLearnTowers = enabled))
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    learnedTowerDao.clearLearnedTowers()
                                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                                        learnedTowerFeedback = context.getString(R.string.learned_towers_cleared)
                                        refreshLearnedTowerSummary()
                                    }
                                }
                            },
                            enabled = learnedTowerCount > 0,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null)
                            Spacer(modifier = Modifier.padding(2.dp))
                            Text(stringResource(R.string.learned_towers_clear), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { learnedTowerExportLauncher.launch("learned_towers.csv") },
                            enabled = learnedTowerCount > 0,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.learned_towers_export), maxLines = 1)
                        }
                    }
                    learnedTowerFeedback?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalGreen
                        )
                    }
                }

                // Optional, signed schedule enrichment is disabled until explicitly opted in and configured.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Optional unknown-train schedule enrichment",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "When enabled, only missing train numbers may be sent to a configured HTTPS service. No PNR, location, cell ID or journey history is sent. Signed, licensed schedules are checked before being saved offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = unknownTrainEnrichmentOptedIn,
                            onCheckedChange = { enabled ->
                                unknownTrainEnrichmentPreferences.setOptedIn(enabled)
                                unknownTrainEnrichmentOptedIn = enabled
                                if (enabled) UnknownTrainEnrichmentScheduler.enqueueIfOptedIn(context)
                            }
                        )
                    }
                    Text(
                        text = "Requires an app build with an enrichment HTTPS endpoint, public-client API token and pinned RSA verification key configured. It remains inactive otherwise.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Classic settings groups. Unavailable optional integrations are shown disabled, not as fake preferences.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "Spot Settings",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = RailBlue
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Spot Notifications", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Not configured in this offline release.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = false, onCheckedChange = {}, enabled = false)
                        }
                        HorizontalDivider()
                        Text(
                            "Speedometer Settings",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = RailBlue
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Speedometer (Beta)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Live speed is displayed from local GPS/Cell-ID tracking when a fresh position is available.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = true,
                                onCheckedChange = {},
                                enabled = false,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = SignalGreen,
                                    checkedBorderColor = SignalGreen
                                )
                            )
                        }
                    }
                }

                // Identifier-free local snapshot only; the copy action uses the Android clipboard.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.tracking_diagnostics_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.tracking_diagnostics_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider()
                        Text(
                            text = stringResource(
                                R.string.tracking_diagnostics_match_source,
                                diagnosticsSnapshot.activeMatchSource.name
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = stringResource(
                                R.string.tracking_diagnostics_inside_gate,
                                stringResource(
                                    if (diagnosticsSnapshot.insideTrainGpsGateEnabled) {
                                        R.string.tracking_diagnostics_on
                                    } else {
                                        R.string.tracking_diagnostics_off
                                    }
                                )
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        val speedValue = diagnosticsSnapshot.smoothedHandoffSpeedKmh
                            ?.takeIf { it.isFinite() && it >= 0.0 }
                            ?.let { stringResource(R.string.tracking_diagnostics_speed_value, it) }
                            ?: stringResource(R.string.tracking_diagnostics_unavailable)
                        Text(
                            text = stringResource(R.string.tracking_diagnostics_speed, speedValue),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = stringResource(
                                R.string.tracking_diagnostics_corridor,
                                diagnosticsSnapshot.lastCorridorCheck.name
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = stringResource(
                                R.string.tracking_diagnostics_learned_count,
                                diagnosticsSnapshot.learnedTowerCount.coerceAtLeast(0)
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(
                            onClick = {
                                diagnosticsCopyFeedback = runCatching {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                        as? ClipboardManager
                                        ?: error("Clipboard unavailable")
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText(
                                            context.getString(R.string.tracking_diagnostics_title),
                                            TrackingDiagnosticsFormatter.format(diagnosticsSnapshot)
                                        )
                                    )
                                }.fold(
                                    onSuccess = { context.getString(R.string.tracking_diagnostics_copied) },
                                    onFailure = { context.getString(R.string.tracking_diagnostics_copy_failed) }
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.tracking_diagnostics_copy))
                        }
                        diagnosticsCopyFeedback?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Default Destination Alarm Threshold
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.alarm_default_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ALARM_PRESETS.forEach { preset ->
                            val selected = settings.defaultAlarmMode == preset.mode &&
                                settings.defaultAlarmThreshold == preset.threshold
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    onSettingsChange(
                                        settings.copy(
                                            defaultAlarmMode = preset.mode,
                                            defaultAlarmThreshold = preset.threshold
                                        )
                                    )
                                },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                    Text(
                        "Alarm tone · Android system notification sound",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Explicit local ping throttling controls; OFF also discards any queued opt-in pings.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Live ping sync",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PingSyncMode.values().forEach { mode ->
                            FilterChip(
                                selected = PingSyncMode.fromKey(settings.pingSyncMode) == mode,
                                onClick = {
                                    onSettingsChange(settings.copy(pingSyncMode = mode.name))
                                    if (mode == PingSyncMode.OFF) {
                                        scope.launch(Dispatchers.IO) {
                                            TrainPingDatabase.getInstance(context).dao().clearOutbox()
                                            PingSyncScheduler.cancelPending(context)
                                        }
                                    }
                                },
                                label = {
                                    Text(
                                        when (mode) {
                                            PingSyncMode.CONSERVATIVE -> "Conservative"
                                            PingSyncMode.BALANCED -> "Balanced"
                                            PingSyncMode.OFF -> "Off"
                                        },
                                        maxLines = 1
                                    )
                                }
                            )
                        }
                    }
                    Text(
                        text = when (PingSyncMode.fromKey(settings.pingSyncMode)) {
                            PingSyncMode.CONSERVATIVE -> "Up to 4 pings/hour and 60 per trip; GPS movement gate 500 m."
                            PingSyncMode.BALANCED -> "Up to 12 pings/hour and 180 per trip; GPS movement gate 300 m."
                            PingSyncMode.OFF -> "No new cloud pings. Pending pings are cleared from this device."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Cell and GPS sharing still requires the separate live-session consent.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Crowdsourced live status disabled in this release to keep active train identity 100% local; UI removed to match Play Data Safety declaration.

                // Local Data Controls
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.data_controls_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onClearRecentSearches()
                                feedback = "Recent searches cleared."
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null)
                            Spacer(modifier = Modifier.padding(2.dp))
                            Text(stringResource(R.string.clear_recent_btn), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                onClearPnrHistory()
                                feedback = "Local PNR history cleared."
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null)
                            Spacer(modifier = Modifier.padding(2.dp))
                            Text(stringResource(R.string.clear_pnr_btn), maxLines = 1)
                        }
                    }
                    TextButton(onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) }) {
                        Text("Privacy Policy")
                    }
                    if (feedback != null) {
                        Text(
                            text = feedback.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalGreen
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "About",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = RailBlue
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = {
                                    uriHandler.openUri(
                                        "https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/blob/main/TERMS_AND_CONDITIONS.md"
                                    )
                                }
                            ) {
                                Text("Terms of Use", color = RailBlue)
                            }
                            TextButton(onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) }) {
                                Text("Privacy Policy", color = RailBlue)
                            }
                            TextButton(
                                onClick = {
                                    uriHandler.openUri("https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/blob/main/THIRD_PARTY_NOTICES.md")
                                }
                            ) {
                                Text("Open source licenses", color = RailBlue)
                            }
                            val versionName = remember(context) {
                                runCatching {
                                    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                                }.getOrDefault("Unavailable")
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("App Version", style = MaterialTheme.typography.bodyMedium)
                                Text(versionName, style = MaterialTheme.typography.labelLarge, color = RailBlue)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(stringResource(R.string.done))
                }
            }
        }
    }
}
