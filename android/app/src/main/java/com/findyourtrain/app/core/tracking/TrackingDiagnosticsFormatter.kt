package com.findyourtrain.app.core.tracking

import java.util.Locale

enum class TrackingMatchSource {
    TOWERS_DB,
    LOCAL_LEARNED,
    GPS_INSIDE_TRAIN,
    NONE
}

enum class TrackingCorridorStatus {
    INSIDE_CORRIDOR,
    OUTSIDE_CORRIDOR,
    UNCHECKED
}

/**
 * Whitelisted, identifier-free values used by the local diagnostics summary.
 * No cell identity, train number, PNR, device ID, or user-provided text enters
 * this snapshot, so formatting cannot accidentally disclose those values.
 */
data class TrackingDiagnosticsSnapshot(
    val activeMatchSource: TrackingMatchSource = TrackingMatchSource.NONE,
    val insideTrainGpsGateEnabled: Boolean = false,
    val smoothedHandoffSpeedKmh: Double? = null,
    val lastCorridorCheck: TrackingCorridorStatus = TrackingCorridorStatus.UNCHECKED,
    val learnedTowerCount: Int = 0
)

/** Pure Kotlin formatter for a read-only local tracking diagnostics snapshot. */
object TrackingDiagnosticsFormatter {

    fun format(snapshot: TrackingDiagnosticsSnapshot): String {
        val speed = snapshot.smoothedHandoffSpeedKmh
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { String.format(Locale.ROOT, "%.1f km/h", it) }
            ?: "--"

        return buildString {
            appendLine("Tracking Diagnostics")
            appendLine("Active match source: " + snapshot.activeMatchSource.name)
            appendLine("Inside Train? GPS gate: " + (if (snapshot.insideTrainGpsGateEnabled) "ON" else "OFF"))
            appendLine("Smoothed handoff speed: " + speed)
            appendLine("Last corridor check: " + snapshot.lastCorridorCheck.name)
            append("Learned towers (local): " + snapshot.learnedTowerCount.coerceAtLeast(0))
        }
    }
}
