package com.findyourtrain.app.core.tracking

/**
 * Pure policy for the two optional alarm-reliability banners.
 *
 * The values are recalculated by the UI whenever its lifecycle owner receives
 * ON_RESUME, so returning from Android Settings immediately updates visibility.
 */
internal data class AlarmPermissionBannerVisibility(
    val showBatteryOptimizationBanner: Boolean,
    val showFullScreenIntentBanner: Boolean
)

internal fun alarmPermissionBannerVisibility(
    apiLevel: Int,
    batteryOptimizationExempt: Boolean,
    fullScreenIntentAllowed: Boolean
): AlarmPermissionBannerVisibility = AlarmPermissionBannerVisibility(
    showBatteryOptimizationBanner = apiLevel >= 23 && !batteryOptimizationExempt,
    showFullScreenIntentBanner = apiLevel >= 34 && !fullScreenIntentAllowed
)
