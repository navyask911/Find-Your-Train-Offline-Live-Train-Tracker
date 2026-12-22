package com.findyourtrain.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.findyourtrain.app.core.monetization.ProPassManager
import com.findyourtrain.app.core.updater.DatabaseUpdater
import com.findyourtrain.app.ui.theme.SignalGreen
import kotlinx.coroutines.launch

private data class RoadmapPhase(val id: Int, val title: String, val detail: String)

private val PHASES = listOf(
    RoadmapPhase(1, "Phase 1 — Foundation & Offline Timetable", "GitHub repo, timetable.db (stations + FTS5 + schedules), offline search."),
    RoadmapPhase(2, "Phase 2 — PNR Manager & External Enquiry", "user_data.db, 48h auto-archiving, clipboard copy, external-browser hand-off; no embedded web content."),
    RoadmapPhase(3, "Phase 3 — Cell Tower Pipeline & Auto-Updater", "Python OpenCelliD + OSM filter -> towers.db.gz & manifest.json."),
    RoadmapPhase(4, "Phase 4 — Offline Live Tracking & Alarms", "GPS / Cell-ID / opted-in crowdsourced fixes, IST DataMeet timetable fallback, animated station route, dead-reckoning & Destination Alarm."),
    RoadmapPhase(5, "Phase 5 — Crowdsourcing & Platform Verification", "Supabase Free opt-in pings, manual Arrived/Departed, 1-tap platform picker."),
    RoadmapPhase(6, "Phase 6 — Real-World Field Testing", "Test Cell ID handovers on Bengaluru local/express corridors."),
    RoadmapPhase(7, "Phase 7 — Monetization, Compliance & Launch", "AdMob + annual pass, Data Safety form, background location demo video.")
)

@Composable
fun UpdatesAboutScreen(
    onOpenSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = remember { DatabaseUpdater(context) }
    val proPass = remember { ProPassManager(context) }

    var timetableVer by remember { mutableStateOf(updater.getLocalTimetableVersion()) }
    var towersVer by remember { mutableStateOf(updater.getLocalTowersVersion()) }
    var isProActive by remember { mutableStateOf(proPass.isProActive()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isUpdating by remember { mutableStateOf(false) }
    var completedPhases by remember { mutableStateOf(setOf(1, 2, 3, 4, 5)) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Zero-Cost Delta Hosting · GitHub Pages + Releases",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = androidx.compose.ui.res.stringResource(com.findyourtrain.app.R.string.updates_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        // Database Versions & Atomic Updater Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("timetable.db", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                            Text("v$timetableVer", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text("towers.db", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                            Text("v$towersVer", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("user_data.db", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                            Text("Local only", style = MaterialTheme.typography.titleSmall, color = SignalGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = !isUpdating,
                            onClick = {
                                isUpdating = true
                                scope.launch {
                                    val res = updater.checkAndUpdate { progress ->
                                        statusMessage = progress
                                    }
                                    timetableVer = res.timetableVersion
                                    towersVer = res.towersVersion
                                    statusMessage = res.message
                                    isUpdating = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                if (isUpdating) "Checking updates..."
                                else androidx.compose.ui.res.stringResource(com.findyourtrain.app.R.string.check_updates)
                            )
                        }
                        if (onOpenSettings != null) {
                            OutlinedButton(
                                onClick = onOpenSettings,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(androidx.compose.ui.res.stringResource(com.findyourtrain.app.R.string.settings))
                            }
                        }
                    }

                    if (statusMessage != null) {
                        Text(
                            text = statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Phase 1–7 Roadmap Checklist
        item {
            Text(
                text = "Phase 1–7 Roadmap (${completedPhases.size}/${PHASES.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(PHASES, key = { it.id }) { phase ->
            val checked = phase.id in completedPhases
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = {
                            completedPhases = if (checked) completedPhases - phase.id else completedPhases + phase.id
                        }
                    )
                    Column(modifier = Modifier.padding(top = 8.dp, end = 8.dp)) {
                        Text(
                            text = phase.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = phase.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Mandatory Disclaimer & Attribution
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "About Find Your Train",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Privately maintained app; not affiliated with Indian Railways or IRCTC.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "Open Data Attribution: Cell-tower data from OpenCelliD (CC BY-SA 4.0); railway polylines and platform tags from OpenStreetMap contributors / Humanitarian OpenStreetMap Team (HOT) via HDX (ODbL); station coordinates and timetable snapshot from DataMeet (CC0).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Data Safety: saved_pnrs stay on-device and are not collected. PNR enquiry opens in the external browser only; no in-app WebView, iframe, scraping, or captcha automation. This app is not affiliated with Indian Railways, IRCTC, or CRIS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Pro Ad-Free Annual Pass (Play Billing Hook)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Find Your Train Pro (Ad-Free Pass)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${ProPassManager.DISPLAY_PRICE_ANNUAL} (target ₹99–₹299/yr). Removes Search/Schedule banners. Destination Alarms are always ad-free for everyone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            val next = !isProActive
                            proPass.setProActive(next)
                            isProActive = next
                            statusMessage = if (next) "Pro preview enabled (banners hidden)." else "Free tier preview enabled."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isProActive) "Pro Active · Disable Preview" else "Preview Pro Ad-Free Mode")
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
