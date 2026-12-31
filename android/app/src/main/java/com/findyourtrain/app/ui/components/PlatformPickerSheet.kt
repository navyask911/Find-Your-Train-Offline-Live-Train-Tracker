package com.findyourtrain.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.findyourtrain.app.core.util.PlatformConsensus
import com.findyourtrain.app.ui.theme.RailBorder
import com.findyourtrain.app.ui.theme.SignalGreen
import com.findyourtrain.app.ui.theme.RailBlue
import com.findyourtrain.app.ui.theme.RailBlueSoft

private val PLATFORM_OPTIONS = listOf("1", "2", "3", "4", "5", "6", "7", "8+")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformPickerSheet(
    stationCode: String,
    stationName: String,
    currentPlatform: String,
    coachReversed: Boolean,
    onToggleCoachReverse: () -> Unit,
    onSelectPlatform: (String) -> Unit,
    onDismiss: () -> Unit,
    pendingReportCounts: Map<String, Int> = emptyMap(),
    isSubmitting: Boolean = false,
    statusMessage: String? = null
) {
    var showCorrectionOptions by remember { mutableStateOf(false) }
    var customPlatform by remember(currentPlatform) {
        mutableStateOf(currentPlatform.takeUnless { it == "—" }.orEmpty())
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Is Platform $currentPlatform correct?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = RailBlue
                )
                Text(
                    text = "$stationName ($stationCode) · Currently showing PF $currentPlatform",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onSelectPlatform(currentPlatform) },
                    enabled = !isSubmitting && currentPlatform.matches(Regex("[A-Za-z0-9]{1,6}")),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalGreen,
                        contentColor = Color.White
                    )
                ) { Text("Yes") }
                OutlinedButton(
                    onClick = { showCorrectionOptions = true },
                    enabled = !isSubmitting,
                    modifier = Modifier.weight(1f)
                ) { Text("No") }
                TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                    Text("Not sure")
                }
            }

            if (showCorrectionOptions) {
                Text(
                    "Choose the correct platform or enter it below.",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                // Thumb-friendly 4x2 platform grid; the selection is persisted through the existing Room callback.
                PLATFORM_OPTIONS.chunked(4).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { pf ->
                        val isCurrent = pf == currentPlatform
                        OutlinedButton(
                            onClick = { onSelectPlatform(pf) },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) SignalGreen else RailBorder
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isCurrent) Color(0xFFF0FDF4) else Color.White,
                                contentColor = if (isCurrent) SignalGreen else MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = pf,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val pending = pendingReportCounts[pf] ?: 0
                                if (pf == currentPlatform) {
                                    Text("Current", style = MaterialTheme.typography.labelSmall)
                                } else if (pending > 0) {
                                    Text(
                                        "$pending/${PlatformConsensus.CONSENSUS_THRESHOLD}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

                OutlinedTextField(
                    value = customPlatform,
                    onValueChange = { customPlatform = it.filter { character -> character.isLetterOrDigit() }.take(6) },
                    label = { Text("Other platform") },
                    singleLine = true,
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onSelectPlatform(customPlatform.trim().uppercase()) },
                    enabled = !isSubmitting && customPlatform.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RailBlue,
                        contentColor = Color.White
                    )
                ) {
                    Text("Save platform")
                }
            }

            if (isSubmitting) {
                Text(
                    "Submitting platform report…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            statusMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Coach direction toggle
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Coach direction",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (coachReversed) "Reverse (Rear → ENG)" else "Normal (ENG → GEN)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = onToggleCoachReverse) {
                        Text("Flip")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Requires ${PlatformConsensus.CONSENSUS_THRESHOLD} matching platform reports before updating.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.padding(4.dp))
                TextButton(onClick = onDismiss) {
                    Text("Skip")
                }
            }
        }
    }
}
