package com.findyourtrain.app.core.sync

import java.net.URI
import java.util.Locale

/**
 * The live Find Your Train Supabase project uses text train numbers and
 * created_at timestamps. Keep this wire contract explicit so Kotlin and SQL
 * cannot silently drift back to the earlier integer/reported_at proposal.
 */
internal object SupabaseApiContract {
    const val PROJECT_URL = "https://iqkglamxzvjgjuntojgg.supabase.co"
    const val TRAIN_PINGS_TIMESTAMP_COLUMN = "created_at"
    const val MANUAL_REPORT_STATUS_COLUMN = "status_note"

    fun hasRequiredMnc(value: Int?): Boolean = value != null

    private val trainNumberPattern = Regex("^[0-9]{1,5}$")
    private val stationCodePattern = Regex("^[A-Z0-9]{2,6}$")
    private val platformNumberPattern = Regex("^[A-Z0-9-]{1,6}$")
    private val reporterHashPattern = Regex("^[a-fA-F0-9]{64}$")

    fun isExpectedProjectUrl(value: String): Boolean = runCatching {
        val uri = URI(value.trim().trimEnd('/'))
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("iqkglamxzvjgjuntojgg.supabase.co", ignoreCase = true) &&
            uri.port == -1 &&
            uri.userInfo == null &&
            uri.rawPath.isNullOrEmpty() &&
            uri.rawQuery == null &&
            uri.rawFragment == null
    }.getOrDefault(false)

    fun isPublishableKey(value: String): Boolean =
        value.trim().startsWith("sb_publishable_") && value.trim().length > "sb_publishable_".length

    fun normalizeTrainNumber(value: Int): String? =
        value.toString().takeIf { value in 1..99_999 && trainNumberPattern.matches(it) }

    fun normalizeStationCode(value: String): String? {
        val normalized = value.trim().uppercase(Locale.ROOT)
        return normalized.takeIf(stationCodePattern::matches)
    }

    fun normalizePlatformNumber(value: String): String? {
        val normalized = value.trim().uppercase(Locale.ROOT)
        return normalized.takeIf(platformNumberPattern::matches)
    }

    fun normalizeEventType(value: String): String? {
        val normalized = value.trim().uppercase(Locale.ROOT)
        return normalized.takeIf { it == "ARRIVED" || it == "DEPARTED" }
    }

    fun isReporterHash(value: String): Boolean = reporterHashPattern.matches(value)
}
