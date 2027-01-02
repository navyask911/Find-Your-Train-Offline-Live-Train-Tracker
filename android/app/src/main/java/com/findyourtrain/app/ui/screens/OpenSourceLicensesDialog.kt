package com.findyourtrain.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun OpenSourceLicensesDialog(onDismissRequest: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Open Source Licenses") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LicenseEntry(
                    "AndroidX, Jetpack Compose, Material 3, Room, AppCompat, Lifecycle, Activity, Navigation and WorkManager",
                    "Apache License 2.0"
                )
                LicenseEntry("Kotlin Coroutines", "Apache License 2.0")
                LicenseEntry("OpenCelliD cell-tower dataset", "Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)")
                LicenseEntry("OpenStreetMap contributors / Humanitarian OpenStreetMap Team railway geometry", "Open Database License (ODbL)")
                LicenseEntry("DataMeet station and timetable snapshot", "CC0 1.0 Public Domain Dedication")
                LicenseEntry("Indian-Railway-Data community timetable snapshot", "MIT License")
                Text(
                    "The proprietary app remains subject to its own terms. Third-party software and data retain their separate license obligations; see THIRD_PARTY_NOTICES.md for sources and attribution details.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismissRequest) { Text("Done") } }
    )
}

@Composable
private fun LicenseEntry(name: String, license: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        Text(license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
