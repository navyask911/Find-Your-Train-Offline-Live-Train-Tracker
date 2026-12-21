package com.findyourtrain.app.core.monetization

import android.content.Context

enum class AdPlacement {
    SEARCH_LIST,
    SCHEDULE_FOOTER,
    LIVE_TRACKER_ALARM,
    PNR_WEBVIEW
}

/**
 * Clean monetization hooks for Find Your Train (Phase 7):
 * - Banner ads are allowed ONLY on Search and Schedule screens.
 * - Banners and interstitials are STRICTLY DISABLED during active Destination Alarms
 *   and inside the PNR WebView autofill portal.
 * - Pro Ad-Free Annual Pass target pricing: ₹99–₹299/year via Google Play Billing.
 */
object AdMobConfig {
    // Official Google AdMob sample banner unit ID (replace before Play Store release)
    const val BANNER_TEST_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
    const val PROD_BANNER_AD_UNIT_ID = ""

    fun activeBannerUnitId(): String =
        PROD_BANNER_AD_UNIT_ID.ifBlank { BANNER_TEST_AD_UNIT_ID }

    fun shouldShowBanner(
        placement: AdPlacement,
        isProActive: Boolean,
        isDestinationAlarmActive: Boolean
    ): Boolean {
        if (isProActive || isDestinationAlarmActive) return false
        return placement == AdPlacement.SEARCH_LIST || placement == AdPlacement.SCHEDULE_FOOTER
    }
}

class ProPassManager(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "find_your_train_billing"
        private const val KEY_PRO_ACTIVE = "pro_ad_free_active"
        const val SKU_ANNUAL_PASS = "fyt_pro_annual_pass" // Target price: ₹199/yr (range ₹99–₹299/yr)
        const val DISPLAY_PRICE_ANNUAL = "₹199 / year"
    }

    fun isProActive(): Boolean = prefs.getBoolean(KEY_PRO_ACTIVE, false)

    /**
     * Hook invoked after Google Play Billing verifies the annual subscription purchase token.
     */
    fun setProActive(active: Boolean) {
        prefs.edit().putBoolean(KEY_PRO_ACTIVE, active).apply()
    }
}
