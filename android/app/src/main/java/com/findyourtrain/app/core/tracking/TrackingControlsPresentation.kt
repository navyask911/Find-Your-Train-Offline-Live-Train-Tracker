package com.findyourtrain.app.core.tracking

internal enum class TrackingStartButtonTone {
    READY,
    ACTIVE
}

internal data class TrackingStartButtonPresentation(
    val label: String,
    val tone: TrackingStartButtonTone,
    val isTracking: Boolean
)

internal fun trackingStartButtonPresentation(isTracking: Boolean) =
    TrackingStartButtonPresentation(
        label = if (isTracking) "Update Alarm" else "Start Live",
        tone = if (isTracking) TrackingStartButtonTone.ACTIVE else TrackingStartButtonTone.READY,
        isTracking = isTracking
    )
