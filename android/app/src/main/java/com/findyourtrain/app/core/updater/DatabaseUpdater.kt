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
import java.security.MessageDigest
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

data class DbManifest(
    val timetableVersion: Int,
    val timetableUrl: String,
    val towersVersion: Int,
    val towersUrl: String,
    val generatedAtUtc: String? = null,
    val timetableSha256: String? = null,
    val towersSha256: String? = null
)

data class UpdateResult(
    val updatedTimetable: Boolean,
    val updatedTowers: Boolean,
    val timetableVersion: Int,
    val towersVersion: Int,
    val message: String,
    val remoteGeneratedAtUtc: String? = null
)

/**
 * Zero-cost delta updater for Find Your Train.
 * - Reads manifest.json and database assets from the public ci-latest GitHub Release.
 * - Compares the release SHA-256 values and validates each gzipped SQLite download before swap.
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
        const val KEY_TIMETABLE_SHA256 = "timetable_sha256"
        const val KEY_TOWERS_SHA256 = "towers_sha256"
        const val BUNDLED_VERSION = 202613
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/manifest.json"
        const val DEFAULT_RELEASE_ASSET_BASE_URL =
            "https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest"
    }

    fun getLocalTimetableVersion(): Int = prefs.getInt(KEY_TIMETABLE_VER, BUNDLED_VERSION)
    fun getLocalTowersVersion(): Int = prefs.getInt(KEY_TOWERS_VER, BUNDLED_VERSION)

    /**
     * Copies pre-bundled assets/timetable.db and assets/towers.db on first launch
     * if they do not exist yet in the app's databases/ directory.
     * Safe to call synchronously before Room.getInstance(); NEVER touches user_data.db.
     */
    fun ensureBundledDatabasesInstalled() {
        val timetableVersion = prefs.getInt(KEY_TIMETABLE_VER, 0)
        val towersVersion = prefs.getInt(KEY_TOWERS_VER, 0)

        val copiedTimetable = copyBundledAsset(
            dbName = TimetableDatabase.DB_NAME,
            replaceExisting = timetableVersion < BUNDLED_VERSION
        )
        if (copiedTimetable) {
            prefs.edit().putInt(KEY_TIMETABLE_VER, BUNDLED_VERSION).apply()
        }

        val copiedTowers = copyBundledAsset(
            dbName = TowersDatabase.DB_NAME,
            replaceExisting = towersVersion < BUNDLED_VERSION
        )
        if (copiedTowers) {
            prefs.edit().putInt(KEY_TOWERS_VER, BUNDLED_VERSION).apply()
        }

        requireInstalledDatabase(TimetableDatabase.DB_NAME, KEY_TIMETABLE_VER)
        requireInstalledDatabase(TowersDatabase.DB_NAME, KEY_TOWERS_VER)
    }

    private fun requireInstalledDatabase(dbName: String, versionKey: String) {
        val databaseFile = context.getDatabasePath(dbName)
        val installedVersion = prefs.getInt(versionKey, 0)
        if (!databaseFile.isFile || databaseFile.length() <= 0L || installedVersion < BUNDLED_VERSION) {
            throw IllegalStateException(
                "Verified real-data asset $dbName (v$BUNDLED_VERSION) is missing or not installed. " +
                    "Reinstall an app build from a successful full-India data pipeline run."
            )
        }
    }

    private fun copyBundledAsset(dbName: String, replaceExisting: Boolean): Boolean {
        val targetFile = context.getDatabasePath(dbName)
        if (targetFile.exists() && targetFile.length() > 0L && !replaceExisting) return false

        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "$dbName.init.tmp")
        val backupFile = File(targetFile.parentFile, "$dbName.bundled.bak")
        return try {
            context.assets.open(dbName).use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 8192)
                    output.fd.sync()
                }
            }
            if (!tempFile.isFile || tempFile.length() <= 0L) {
                tempFile.delete()
                throw IOException("Bundled asset $dbName is empty.")
            }

            // MainActivity installs the assets before Room is opened. Close defensively
            // as the updater is also used from the instrumentation test.
            if (dbName == TimetableDatabase.DB_NAME) TimetableDatabase.closeAndReset()
            if (dbName == TowersDatabase.DB_NAME) TowersDatabase.closeAndReset()

            File("${targetFile.path}-wal").delete()
            File("${targetFile.path}-shm").delete()
            if (backupFile.exists()) backupFile.delete()
            val hadTarget = targetFile.exists()
            if (hadTarget && !targetFile.renameTo(backupFile)) {
                tempFile.delete()
                throw IOException("Could not back up existing $dbName before bundled refresh.")
            }

            if (tempFile.renameTo(targetFile)) {
                backupFile.delete()
                true
            } else {
                if (backupFile.exists()) backupFile.renameTo(targetFile)
                tempFile.delete()
                false
            }
        } catch (_: IOException) {
            tempFile.delete()
            if (!targetFile.exists() && backupFile.exists()) backupFile.renameTo(targetFile)
            false
        }
    }

    suspend fun checkAndUpdate(
        onProgress: (String) -> Unit = {}
    ): UpdateResult = withContext(Dispatchers.IO) {
        onProgress("Checking the ci-latest GitHub Release manifest.json...")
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
        var timetableUpdateFailed = false
        var towersUpdateFailed = false

        val localTimetableVer = getLocalTimetableVersion()
        val localTimetableSha = prefs.getString(KEY_TIMETABLE_SHA256, null)
        val timetableContentChanged = !manifest.timetableSha256.isNullOrBlank() &&
            manifest.timetableSha256 != localTimetableSha
        if (manifest.timetableVersion > localTimetableVer || timetableContentChanged) {
            onProgress("Checking timetable.db.gz (v${manifest.timetableVersion})...")
            val ok = downloadAndSwapDatabase(
                fileUrl = manifest.timetableUrl,
                dbName = TimetableDatabase.DB_NAME,
                expectedCompressedSha256 = manifest.timetableSha256,
                onBeforeSwap = { TimetableDatabase.closeAndReset() }
            )
            if (ok) {
                prefs.edit().apply {
                    putInt(KEY_TIMETABLE_VER, manifest.timetableVersion)
                    manifest.timetableSha256?.let { putString(KEY_TIMETABLE_SHA256, it) }
                }.apply()
                updatedTimetable = true
            } else {
                timetableUpdateFailed = true
            }
        }

        val localTowersVer = getLocalTowersVersion()
        val localTowersSha = prefs.getString(KEY_TOWERS_SHA256, null)
        val towersContentChanged = !manifest.towersSha256.isNullOrBlank() &&
            manifest.towersSha256 != localTowersSha
        if (manifest.towersVersion > localTowersVer || towersContentChanged) {
            onProgress("Checking towers.db.gz (v${manifest.towersVersion})...")
            val ok = downloadAndSwapDatabase(
                fileUrl = manifest.towersUrl,
                dbName = TowersDatabase.DB_NAME,
                expectedCompressedSha256 = manifest.towersSha256,
                onBeforeSwap = { TowersDatabase.closeAndReset() }
            )
            if (ok) {
                prefs.edit().apply {
                    putInt(KEY_TOWERS_VER, manifest.towersVersion)
                    manifest.towersSha256?.let { putString(KEY_TOWERS_SHA256, it) }
                }.apply()
                updatedTowers = true
            } else {
                towersUpdateFailed = true
            }
        }

        val summary = when {
            updatedTimetable && updatedTowers ->
                "Updated timetable & tower maps (user_data.db untouched)."
            updatedTimetable && towersUpdateFailed ->
                "Updated timetable.db; towers.db download or SHA-256 verification failed, so the previous tower map was kept."
            updatedTowers && timetableUpdateFailed ->
                "Updated towers.db; timetable.db download or SHA-256 verification failed, so the previous timetable was kept."
            updatedTimetable ->
                "Updated timetable.db to v${manifest.timetableVersion}."
            updatedTowers ->
                "Updated towers.db to v${manifest.towersVersion}."
            timetableUpdateFailed || towersUpdateFailed ->
                "A newer release database was found, but its download or SHA-256 verification failed. Existing databases were kept."
            else ->
                "All offline databases are already up to date."
        }

        UpdateResult(
            updatedTimetable = updatedTimetable,
            updatedTowers = updatedTowers,
            timetableVersion = getLocalTimetableVersion(),
            towersVersion = getLocalTowersVersion(),
            message = summary,
            remoteGeneratedAtUtc = manifest.generatedAtUtc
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
                // The CI release contains the manifest and both gzipped SQLite assets together.
                // Use the release asset URLs directly so the in-app updater does not depend on
                // GitHub Pages deployment being enabled for this repository.
                DbManifest(
                    timetableVersion = json.getInt("timetable_version"),
                    timetableUrl = "$DEFAULT_RELEASE_ASSET_BASE_URL/timetable.db.gz",
                    towersVersion = json.getInt("towers_version"),
                    towersUrl = "$DEFAULT_RELEASE_ASSET_BASE_URL/towers.db.gz",
                    generatedAtUtc = json.optString("generated_at_utc").takeIf { it.isNotBlank() && it != "null" },
                    timetableSha256 = json.optString("timetable_sha256").takeIf { it.matches(Regex("(?i)^[a-f0-9]{64}$")) },
                    towersSha256 = json.optString("towers_sha256").takeIf { it.matches(Regex("(?i)^[a-f0-9]{64}$")) }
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
        expectedCompressedSha256: String? = null,
        onBeforeSwap: () -> Unit
    ): Boolean {
        val targetFile = context.getDatabasePath(dbName)
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "$dbName.tmp")
        val tempGzipFile = File(targetFile.parentFile, "$dbName.download.gz")
        val backupFile = File(targetFile.parentFile, "$dbName.bak")

        return try {
            val conn = (URL(fileUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return false
                FileOutputStream(tempGzipFile).use { out ->
                    conn.inputStream.use { input -> input.copyTo(out, bufferSize = 8192) }
                }
            } finally {
                conn.disconnect()
            }

            if (!tempGzipFile.exists() || tempGzipFile.length() == 0L) {
                tempGzipFile.delete()
                return false
            }
            if (!expectedCompressedSha256.isNullOrBlank()) {
                val actualSha = sha256(tempGzipFile)
                if (!actualSha.equals(expectedCompressedSha256, ignoreCase = true)) {
                    tempGzipFile.delete()
                    return false
                }
            }
            GZIPInputStream(BufferedInputStream(tempGzipFile.inputStream())).use { gzipIn ->
                FileOutputStream(tempFile).use { out ->
                    gzipIn.copyTo(out, bufferSize = 8192)
                }
            }
            tempGzipFile.delete()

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
            tempGzipFile.delete()
            if (!targetFile.exists() && backupFile.exists()) {
                backupFile.renameTo(targetFile)
            }
            false
        } finally {
            tempGzipFile.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
