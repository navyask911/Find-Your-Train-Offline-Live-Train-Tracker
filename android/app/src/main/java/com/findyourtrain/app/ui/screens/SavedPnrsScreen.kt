package com.findyourtrain.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.widget.Toast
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.findyourtrain.app.R
import com.findyourtrain.app.core.pnr.OfficialPnrEnquiry
import com.findyourtrain.app.core.work.ChartPreparedWorker
import com.findyourtrain.app.data.user.SavedPnrEntity
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.theme.SignalGreen
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date

@Composable
fun SavedPnrsScreen(
    userDb: UserDataDatabase,
    onTrackTrain: (Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cutoff = System.currentTimeMillis() - UserDataDatabase.ARCHIVE_THRESHOLD_MS

    val activePnrs by userDb.dao().observeActivePnrs(cutoff).collectAsState(initial = emptyList())
    val pastPnrs by userDb.dao().observePastPnrs(cutoff).collectAsState(initial = emptyList())

    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }

    val displayed = if (selectedTab == 0) activePnrs else pastPnrs

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "100% On-Device (user_data.db) · Never Uploaded",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalGreen
                )
                Text(
                    text = "Saved PNRs",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "PNR enquiry opens in your external browser. This app is not affiliated with Indian Railways, IRCTC, or CRIS.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(onClick = { showAddDialog = true }) {
                Text("Add PNR")
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Active (${activePnrs.size})") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Past Trips (${pastPnrs.size})") }
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (displayed.isEmpty()) {
                item {
                    Text(
                        text = if (selectedTab == 0) {
                            "No active PNRs yet. Add a 10-digit PNR for secure on-device storage and quick external status checks."
                        } else {
                            "Trips older than 48 hours automatically archive here."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
            }

            items(displayed, key = { it.pnrNumber }) { pnr ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${pnr.label ?: "Saved Trip"} · ${pnr.fromStation ?: "—"} → ${pnr.toStation ?: "—"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = pnr.pnrNumber,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Status note: ${pnr.lastStatus ?: "Not checked yet"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                OfficialPnrEnquiry.open(context, pnr.pnrNumber)
                            }
                        ) {
                            Text("Check Status on Official Indian Railways Website")
                        }
                        Text(
                            text = "External utility link · Opens outside the app.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("PNR", pnr.pnrNumber))
                                    Toast.makeText(context, "Copied ${pnr.pnrNumber}", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("Copy")
                            }
                            pnr.trainNo?.let { trainNo ->
                                TextButton(onClick = { onTrackTrain(trainNo) }) {
                                    Text("Live Train")
                                }
                            }
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        userDb.dao().deletePnr(pnr.pnrNumber)
                                        ChartPreparedWorker.cancel(context, pnr.pnrNumber)
                                    }
                                }
                            ) {
                                Text("Delete")
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showAddDialog) {
        var pnrText by remember { mutableStateOf("") }
        var labelText by remember { mutableStateOf("") }
        var trainText by remember { mutableStateOf("") }
        var fromText by remember { mutableStateOf("") }
        var toText by remember { mutableStateOf("") }
        val defaultDepartureAtMs = remember {
            Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
        }
        var departureAtMs by remember { mutableStateOf(defaultDepartureAtMs) }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Save PNR Locally") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pnrText,
                        onValueChange = {
                            pnrText = it.filter(Char::isDigit).take(10)
                            error = null
                        },
                        label = { Text("10-digit PNR *") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { labelText = it },
                        label = { Text("Trip label") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = trainText,
                        onValueChange = { trainText = it.filter(Char::isDigit).take(5) },
                        label = { Text("Train number") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = fromText,
                            onValueChange = { fromText = it.uppercase().take(5) },
                            label = { Text("From") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = toText,
                            onValueChange = { toText = it.uppercase().take(5) },
                            label = { Text("To") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val selected = Calendar.getInstance().apply { timeInMillis = departureAtMs }
                                DatePickerDialog(
                                    context,
                                    { _, year, month, day ->
                                        departureAtMs = Calendar.getInstance().apply {
                                            timeInMillis = departureAtMs
                                            set(Calendar.YEAR, year)
                                            set(Calendar.MONTH, month)
                                            set(Calendar.DAY_OF_MONTH, day)
                                        }.timeInMillis
                                    },
                                    selected.get(Calendar.YEAR),
                                    selected.get(Calendar.MONTH),
                                    selected.get(Calendar.DAY_OF_MONTH)
                                ).show()
                            }
                        ) {
                            Text("${context.getString(R.string.chart_prepared_departure_date)}: ${DateFormat.getDateFormat(context).format(Date(departureAtMs))}")
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val selected = Calendar.getInstance().apply { timeInMillis = departureAtMs }
                                TimePickerDialog(
                                    context,
                                    { _, hour, minute ->
                                        departureAtMs = Calendar.getInstance().apply {
                                            timeInMillis = departureAtMs
                                            set(Calendar.HOUR_OF_DAY, hour)
                                            set(Calendar.MINUTE, minute)
                                            set(Calendar.SECOND, 0)
                                            set(Calendar.MILLISECOND, 0)
                                        }.timeInMillis
                                    },
                                    selected.get(Calendar.HOUR_OF_DAY),
                                    selected.get(Calendar.MINUTE),
                                    DateFormat.is24HourFormat(context)
                                ).show()
                            }
                        ) {
                            Text("${context.getString(R.string.chart_prepared_departure_time)}: ${DateFormat.getTimeFormat(context).format(Date(departureAtMs))}")
                        }
                    }
                    if (error != null) {
                        Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (pnrText.length != 10) {
                            error = "PNR must be exactly 10 digits."
                            return@Button
                        }
                        val journeyMs = departureAtMs
                        scope.launch {
                            userDb.dao().upsertPnr(
                                SavedPnrEntity(
                                    pnrNumber = pnrText,
                                    label = labelText.ifBlank { "Saved Trip" },
                                    trainNo = trainText.toIntOrNull(),
                                    journeyDate = journeyMs,
                                    fromStation = fromText.trim().takeIf { it.isNotEmpty() },
                                    toStation = toText.trim().takeIf { it.isNotEmpty() },
                                    lastStatus = "Not checked yet",
                                    lastCheckedAt = System.currentTimeMillis(),
                                    isPinned = false
                                )
                            )
                            ChartPreparedWorker.schedule(
                                context = context,
                                pnrNumber = pnrText,
                                label = labelText.ifBlank { "Saved Trip" },
                                departureAtMs = journeyMs
                            )
                        }
                        showAddDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}
