package com.findyourtrain.app.core.updater

import android.content.Context
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.towers.TowersDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

data class DbManifest(
    val timetableVersion: Int,
    val timetableUrl: String,
    val towersVersion: Int,
    val towersUrl: String
)

data class UpdateResult(
    val updatedTimetable: Boolean,
    val updatedTowers: Boolean,
    val timetableVersion: Int,
    val towersVersion: Int,
    val message: String
)

/**
 * Zero-cost delta updater for Find Your Train.
 * - Reads manifest.json from GitHub Pages.
 * - Downloads gzipped SQLite assets from GitHub Releases into a .tmp file.
 * - Safely closes Room, clears WAL/SHM sidecar files, and swaps atomically.
 * - NEVER touches user_data.db (saved_pnrs remain 100% intact).
 */
class DatabaseUpdater(
    private val context: Context,
    private val manifestUrl: String = DEFAULT_MANIFEST_URL
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        const val PREFS_NAME = "db_versions"
        const val KEY_TIMETABLE_VER = "timetable_version"
        const val KEY_TOWERS_VER = "towers_version"
        const val BUNDLED_VERSION = 202613
        const val DEFAULT_MANIFEST_URL =
            "https://navyask911.github.io/Find-Your-Train-Offline-Live-Train-Tracker/manifest.json"
    }

    fun getLocalTimetableVersion(): Int = prefs.getInt(KEY_TIMETABLE_VER, BUNDLED_VERSION)
    fun getLocalTowersVersion(): Int = prefs.getInt(KEY_TOWERS_VER, BUNDLED_VERSION)

    /**
     * Copies pre-bundled assets/timetable.db and assets/towers.db on first launch
     * if they do not exist yet in the app's databases/ directory.
     * Safe to call synchronously before Room.getInstance(); NEVER touches user_data.db.
     */
    fun ensureBundledDatabasesInstalled() {
        val copiedTimetable = copyAssetIfMissing(TimetableDatabase.DB_NAME)
        if (copiedTimetable && !prefs.contains(KEY_TIMETABLE_VER)) {
            prefs.edit().putInt(KEY_TIMETABLE_VER, BUNDLED_VERSION).apply()
        }

        val copiedTowers = copyAssetIfMissing(TowersDatabase.DB_NAME)
        if (copiedTowers && !prefs.contains(KEY_TOWERS_VER)) {
            prefs.edit().putInt(KEY_TOWERS_VER, BUNDLED_VERSION).apply()
        }

        requireInstalledDatabase(TimetableDatabase.DB_NAME)
        requireInstalledDatabase(TowersDatabase.DB_NAME)
    }

    private fun requireInstalledDatabase(dbName: String) {
        val databaseFile = context.getDatabasePath(dbName)
        if (!databaseFile.isFile || databaseFile.length() <= 0L) {
            throw IllegalStateException(
                "Verified real-data asset $dbName is missing. Install an app build from a successful full-India data pipeline run."
            )
        }
    }

    private fun copyAssetIfMissing(dbName: String): Boolean {
        val targetFile = context.getDatabasePath(dbName)
        if (targetFile.exists() && targetFile.length() > 0L) return false

        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "$dbName.init.tmp")
        return try {
            context.assets.open(dbName).use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 8192)
                }
            }
            File("${targetFile.path}-wal").delete()
            File("${targetFile.path}-shm").delete()
            if (tempFile.renameTo(targetFile)) {
                true
            } else {
                tempFile.delete()
                false
            }
        } catch (_: IOException) {
            tempFile.delete()
            false
        }
    }

    suspend fun checkAndUpdate(
        onProgress: (String) -> Unit = {}
    ): UpdateResult = withContext(Dispatchers.IO) {
        onProgress("Checking GitHub Pages manifest.json...")
        val manifest = fetchManifest()
            ?: return@withContext UpdateResult(
                updatedTimetable = false,
                updatedTowers = false,
                timetableVersion = getLocalTimetableVersion(),
                towersVersion = getLocalTowersVersion(),
                message = "Could not reach update manifest. Continuing offline."
            )

        var updatedTimetable = false
        var updatedTowers = false

        val localTimetableVer = getLocalTimetableVersion()
        if (manifest.timetableVersion > localTimetableVer) {
            onProgress("Downloading timetable.db.gz (v${manifest.timetableVersion})...")
            val ok = downloadAndSwapDatabase(
                fileUrl = manifest.timetableUrl,
                dbName = TimetableDatabase.DB_NAME,
                onBeforeSwap = { TimetableDatabase.closeAndReset() }
            )
            if (ok) {
                prefs.edit().putInt(KEY_TIMETABLE_VER, manifest.timetableVersion).apply()
                updatedTimetable = true
            }
        }

        val localTowersVer = getLocalTowersVersion()
        if (manifest.towersVersion > localTowersVer) {
            onProgress("Downloading towers.db.gz (v${manifest.towersVersion})...")
            val ok = downloadAndSwapDatabase(
                fileUrl = manifest.towersUrl,
                dbName = TowersDatabase.DB_NAME,
                onBeforeSwap = { TowersDatabase.closeAndReset() }
            )
            if (ok) {
                prefs.edit().putInt(KEY_TOWERS_VER, manifest.towersVersion).apply()
                updatedTowers = true
            }
        }

        val summary = when {
            updatedTimetable && updatedTowers ->
                "Updated timetable & tower maps (user_data.db untouched)."
            updatedTimetable ->
                "Updated timetable.db to v${manifest.timetableVersion}."
            updatedTowers ->
                "Updated towers.db to v${manifest.towersVersion}."
            else ->
                "All offline databases are already up to date."
        }

        UpdateResult(
            updatedTimetable = updatedTimetable,
            updatedTowers = updatedTowers,
            timetableVersion = getLocalTimetableVersion(),
            towersVersion = getLocalTowersVersion(),
            message = summary
        )
    }

    private fun fetchManifest(): DbManifest? = try {
        val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) null
            else {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                DbManifest(
                    timetableVersion = json.getInt("timetable_version"),
                    timetableUrl = json.getString("timetable_url"),
                    towersVersion = json.getInt("towers_version"),
                    towersUrl = json.getString("towers_url")
                )
            }
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    private fun downloadAndSwapDatabase(
        fileUrl: String,
        dbName: String,
        onBeforeSwap: () -> Unit
    ): Boolean {
        val targetFile = context.getDatabasePath(dbName)
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "$dbName.tmp")
        val backupFile = File(targetFile.parentFile, "$dbName.bak")

        return try {
            val conn = (URL(fileUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return false
                GZIPInputStream(BufferedInputStream(conn.inputStream)).use { gzipIn ->
                    FileOutputStream(tempFile).use { out ->
                        gzipIn.copyTo(out, bufferSize = 8192)
                    }
                }
            } finally {
                conn.disconnect()
            }

            if (!tempFile.exists() || tempFile.length() == 0L) {
                tempFile.delete()
                return false
            }

            // Close Room instance cleanly before file swap
            onBeforeSwap()

            // Remove SQLite WAL/SHM sidecar files so the new DB opens cleanly
            File("${targetFile.path}-wal").delete()
            File("${targetFile.path}-shm").delete()

            if (backupFile.exists()) backupFile.delete()
            if (targetFile.exists()) {
                targetFile.renameTo(backupFile)
            }

            val swapped = tempFile.renameTo(targetFile)
            if (swapped) {
                backupFile.delete()
                true
            } else {
                // Roll back original DB if rename fails
                if (backupFile.exists()) backupFile.renameTo(targetFile)
                tempFile.delete()
                false
            }
        } catch (_: Exception) {
            tempFile.delete()
            if (!targetFile.exists() && backupFile.exists()) {
                backupFile.renameTo(targetFile)
            }
            false
        }
    }
}
