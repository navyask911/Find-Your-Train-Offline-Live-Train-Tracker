package com.findyourtrain.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.findyourtrain.app.core.monetization.AdMobConfig
import com.findyourtrain.app.core.monetization.AdPlacement

/**
 * Lightweight AdMob banner slot placeholder for Search/Schedule screens.
 * Automatically hidden when Pro Ad-Free pass is active or a Destination Alarm is running.
 * Replace inner Text with an AndroidView(AdView) once `play-services-ads` is enabled.
 */
@Composable
fun AdBannerPlaceholder(
    placement: AdPlacement,
    isProActive: Boolean,
    isDestinationAlarmActive: Boolean,
    modifier: Modifier = Modifier
) {
    if (!AdMobConfig.shouldShowBanner(placement, isProActive, isDestinationAlarmActive)) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Ad slot (Search/Schedule only · Never during alarms)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "AdMob",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
