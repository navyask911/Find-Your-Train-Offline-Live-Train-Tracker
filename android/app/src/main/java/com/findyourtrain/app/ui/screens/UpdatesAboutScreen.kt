package com.findyourtrain.app.ui.screens

import android.content.Context
import android.widget.Toast
import com.findyourtrain.app.BuildConfig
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.findyourtrain.app.core.navigation.ExternalBrowserLauncher
import com.findyourtrain.app.core.updater.DatabaseUpdater
import com.findyourtrain.app.data.user.SavedLiveTrainEntity
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.theme.SignalGreen
import kotlinx.coroutines.launch

private val MAIN_ENQUIRIES = listOf(
    "Spot Your Train",
    "Live Station",
    "Train Schedule",
    "Trains B/w Stations",
    "Train Exception Info"
)

private val MORE_INFO_LINKS = listOf(
    "Station Time Table",
    "Parcel Special Trains",
    "Average Delay",
    "Heritage Trains"
)

private val USEFUL_LINKS = listOf(
    "PNR Status",
    "Seat Availability",
    "Ticket Booking",
    "Freight Business",
    "Mumbai Suburban (Western)",
    "Mumbai Suburban (Central and Harbour)"
)

private fun openOfficialNtes(context: Context) {
    if (!ExternalBrowserLauncher.openOfficialNtes(context)) {
        Toast.makeText(context, "No browser is available to open the NTES website.", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun NtesShortcut(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp)
    ) { Text(label) }
}

@Composable
private fun ExpandableNtesSection(
    title: String,
    links: List<String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenLink: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title"
                )
            }
        }
        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                links.forEach { label -> NtesShortcut(label) { onOpenLink(label) } }
            }
        }
    }
}

@Composable
fun UpdatesAboutScreen(
    userDb: UserDataDatabase,
    onOpenTrain: (Int) -> Unit,
    onOpenSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val updater = remember { DatabaseUpdater(context) }

    var timetableVer by remember { mutableStateOf(updater.getLocalTimetableVersion()) }
    var towersVer by remember { mutableStateOf(updater.getLocalTowersVersion()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isUpdating by remember { mutableStateOf(false) }
    var showComplianceDialog by remember { mutableStateOf(true) }
    var showOpenSourceLicenses by remember { mutableStateOf(false) }
    var moreInfoExpanded by remember { mutableStateOf(false) }
    var usefulLinksExpanded by remember { mutableStateOf(false) }

    val activeLiveTrains by userDb.dao().observeActiveLiveTrains().collectAsState(initial = emptyList())
    fun openNtesLink() = openOfficialNtes(context)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline databases · NTES utilities", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        androidx.compose.ui.res.stringResource(com.findyourtrain.app.R.string.updates_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = { showComplianceDialog = true }) {
                    Icon(Icons.Default.Info, contentDescription = "NTES link and privacy information")
                }
            }
        }

        // No banner, interstitial, rewarded, or promotional ads are rendered on this screen.
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("timetable.db", style = MaterialTheme.typography.labelMedium)
                            Text("v$timetableVer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text("towers.db", style = MaterialTheme.typography.labelMedium)
                            Text("v$towersVer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("user_data.db", style = MaterialTheme.typography.labelMedium)
                            Text("Local only", style = MaterialTheme.typography.titleSmall, color = SignalGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !isUpdating,
                            onClick = {
                                isUpdating = true
                                scope.launch {
                                    val result = updater.checkAndUpdate { progress -> statusMessage = progress }
                                    timetableVer = result.timetableVersion
                                    towersVer = result.towersVersion
                                    statusMessage = result.message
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
                            OutlinedButton(onClick = onOpenSettings, shape = RoundedCornerShape(10.dp)) {
                                Text(androidx.compose.ui.res.stringResource(com.findyourtrain.app.R.string.settings))
                            }
                        }
                    }
                    statusMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Official NTES Utilities", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Main Enquiries · More Info · Useful Links", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Main Enquiries", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    MAIN_ENQUIRIES.forEach { label -> NtesShortcut(label, ::openNtesLink) }
                    ExpandableNtesSection(
                        title = "More Info",
                        links = MORE_INFO_LINKS,
                        expanded = moreInfoExpanded,
                        onToggle = { moreInfoExpanded = !moreInfoExpanded },
                        onOpenLink = { _ -> openNtesLink() }
                    )
                    ExpandableNtesSection(
                        title = "Useful Links",
                        links = USEFUL_LINKS,
                        expanded = usefulLinksExpanded,
                        onToggle = { usefulLinksExpanded = !usefulLinksExpanded },
                        onOpenLink = { _ -> openNtesLink() }
                    )
                    Text(
                        "All shortcuts open the NTES website in your external browser. No advertising is displayed on this page or during the hand-off.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Text("My Active Trains · Stored only in user_data.db", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Train searches you open in Live Tracker stay here until you mark them complete or remove them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (activeLiveTrains.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(12.dp)) {
                    Text(
                        "No active train searches yet. Open a train in Live Tracker to save it here.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(activeLiveTrains, key = { it.trainNo }) { train ->
                ActiveLiveTrainCard(
                    train = train,
                    onOpen = { onOpenTrain(train.trainNo) },
                    onComplete = { scope.launch { userDb.dao().markLiveTrainComplete(train.trainNo) } },
                    onRemove = { scope.launch { userDb.dao().removeLiveTrain(train.trainNo) } }
                )
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("About Find Your Train", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "© 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "Privately maintained app; not affiliated with Indian Railways, IRCTC, or CRIS.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "Open Data Attribution: Cell-tower data from OpenCelliD (CC BY-SA 4.0); railway polylines and platform tags from OpenStreetMap contributors / Humanitarian OpenStreetMap Team (HOT) via HDX (ODbL); station coordinates and timetable snapshot from DataMeet (CC0).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showOpenSourceLicenses = true }) {
                            Text("Open Source Licenses")
                        }
                        TextButton(onClick = { uriHandler.openUri(PRIVACY_POLICY_URL) }) {
                            Text("Privacy Policy")
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showOpenSourceLicenses) {
        OpenSourceLicensesDialog(onDismissRequest = { showOpenSourceLicenses = false })
    }

    if (showComplianceDialog) {
        AlertDialog(
            onDismissRequest = { showComplianceDialog = false },
            icon = { Icon(Icons.Default.Info, contentDescription = null) },
            title = { Text("About external NTES links") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This app is privately maintained and is not affiliated with Indian Railways, IRCTC, or CRIS.")
                    Text("We do not scrape railway websites, do not violate Indian Railways platform terms, and do not run ads or use NTES data commercially on this screen.")
                    Text("All official enquiry shortcuts open externally in your browser on the National Train Enquiry System (NTES).")
                    Text("For any live train number you search or open in this app, Cell ID and optional GPS are compared on-device against our offline towers.db and timetable.db databases to estimate train location locally.")
                }
            },
            confirmButton = {
                TextButton(onClick = { showComplianceDialog = false; openNtesLink() }) { Text("Open NTES website") }
            },
            dismissButton = {
                TextButton(onClick = { showComplianceDialog = false }) { Text("Done") }
            }
        )
    }
}

@Composable
private fun ActiveLiveTrainCard(
    train: SavedLiveTrainEntity,
    onOpen: () -> Unit,
    onComplete: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Train ${train.trainNo.toString().padStart(5, '0')}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "Last opened: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(train.lastOpenedAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Open live tracker") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onComplete) { Text("Mark complete") }
                TextButton(onClick = onRemove) { Text("Remove") }
            }
        }
    }
}
