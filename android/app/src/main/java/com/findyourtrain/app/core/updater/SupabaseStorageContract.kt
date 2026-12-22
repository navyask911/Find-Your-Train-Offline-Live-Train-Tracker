package com.findyourtrain.app.core.updater

import java.net.URI

/**
 * Public Storage URL allow-list for the single Find Your Train Supabase project.
 * A manifest cannot redirect the updater to an arbitrary host or object path.
 */
internal object SupabaseStorageContract {
    const val PROJECT_HOST = "iqkglamxzvjgjuntojgg.supabase.co"
    const val BUCKET_ID = "fytt-public-assets"
    const val STORAGE_MANIFEST_URL =
        "https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/manifests/manifest.json"
    const val LEGACY_MANIFEST_URL =
        "https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/manifest.json"
    const val LEGACY_RELEASE_ASSET_BASE_URL =
        "https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest"
    const val MAX_SINGLE_FILE_BYTES = 50L * 1024L * 1024L

    fun isAllowedManifestUrl(value: String): Boolean =
        value == STORAGE_MANIFEST_URL || value == LEGACY_MANIFEST_URL

    fun isAllowedDatabaseUrl(
        value: String,
        assetName: String,
        version: Int,
        sha256: String
    ): Boolean {
        if (assetName != "timetable" && assetName != "towers") return false
        if (version <= 0 || !sha256.matches(Regex("(?i)^[a-f0-9]{64}$"))) return false

        return runCatching {
            val uri = URI(value)
            val expectedFile = if (assetName == "timetable") "timetable.db.gz" else "towers.db.gz"
            val expectedPath = "/storage/v1/object/public/$BUCKET_ID/bundles/$assetName/v$version/$sha256/$expectedFile"
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals(PROJECT_HOST, ignoreCase = true) &&
                uri.port == -1 &&
                uri.userInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                uri.path == expectedPath
        }.getOrDefault(false)
    }
}
