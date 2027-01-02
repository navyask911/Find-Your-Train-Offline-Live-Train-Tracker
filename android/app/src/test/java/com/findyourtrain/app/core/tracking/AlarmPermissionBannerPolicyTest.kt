package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmPermissionBannerPolicyTest {
    @Test
    fun resumedPermissionSnapshotHidesEachBannerAsSoonAsAccessIsGranted() {
        val bothDenied = alarmPermissionBannerVisibility(
            apiLevel = 34,
            batteryOptimizationExempt = false,
            fullScreenIntentAllowed = false
        )
        assertTrue(bothDenied.showBatteryOptimizationBanner)
        assertTrue(bothDenied.showFullScreenIntentBanner)

        val batteryGranted = alarmPermissionBannerVisibility(
            apiLevel = 34,
            batteryOptimizationExempt = true,
            fullScreenIntentAllowed = false
        )
        assertFalse(batteryGranted.showBatteryOptimizationBanner)
        assertTrue(batteryGranted.showFullScreenIntentBanner)

        val bothGranted = alarmPermissionBannerVisibility(
            apiLevel = 34,
            batteryOptimizationExempt = true,
            fullScreenIntentAllowed = true
        )
        assertFalse(bothGranted.showBatteryOptimizationBanner)
        assertFalse(bothGranted.showFullScreenIntentBanner)
    }

    @Test
    fun unsupportedApisDoNotShowPermissionBanners() {
        val visibility = alarmPermissionBannerVisibility(
            apiLevel = 32,
            batteryOptimizationExempt = true,
            fullScreenIntentAllowed = false
        )
        assertFalse(visibility.showBatteryOptimizationBanner)
        assertFalse(visibility.showFullScreenIntentBanner)
    }
}
