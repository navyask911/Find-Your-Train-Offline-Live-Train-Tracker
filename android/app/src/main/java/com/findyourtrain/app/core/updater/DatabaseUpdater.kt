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
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

data class DbManifest(
    val timetableVersion: Int,
    val timetableUrl: String,
    val towersVersion: Int,
    val towersUrl: String,
    val generatedAtUtc: String? = null,
    val timetableSha256: String? = null,
    val towersSha256: String? = null,
    val timetableSizeBytes: Long? = null,
    val towersSizeBytes: Long? = null,
    val maximumCompressedSizeBytes: Long? = null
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
 * Offline-first updater for Find Your Train.
 *
 * - Tries the project-scoped public Supabase Storage manifest first.
 * - Falls back to the existing ci-latest GitHub Release while Storage assets
 *   are being provisioned or temporarily unavailable.
 * - Accepts only content-addressed objects from the exact Supabase project
 *   and bucket; validates compressed size, SHA-256 and the SQLite file header.
 * - Safely swaps only timetable.db and towers.db.
 * - NEVER opens, replaces, or otherwise touches user_data.db.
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
        const val DEFAULT_MANIFEST_URL = SupabaseStorageContract.STORAGE_MANIFEST_URL
        const val LEGACY_MANIFEST_URL = SupabaseStorageContract.LEGACY_MANIFEST_URL
        const val DEFAULT_RELEASE_ASSET_BASE_URL = SupabaseStorageContract.LEGACY_RELEASE_ASSET_BASE_URL
    }

    fun getLocalTimetableVersion(): Int = prefs.getInt(KEY_TIMETABLE_VER, BUNDLED_VERSION)
    fun getLocalTowersVersion(): Int = prefs.getInt(KEY_TOWERS_VER, BUNDLED_VERSION)

    /**
     * Copies pre-bundled assets/timetable.db and assets/towers.db on first launch.
     * Safe before Room opens; NEVER touches user_data.db.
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
        onProgress("Checking Supabase Storage manifest (GitHub release fallback enabled)...")
        val manifest = fetchManifest()
            ?: return@withContext UpdateResult(
                updatedTimetable = false,
                updatedTowers = false,
                timetableVersion = getLocalTimetableVersion(),
                towersVersion = getLocalTowersVersion(),
                message = "Could not reach a verified update manifest. Continuing offline."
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
                expectedCompressedSizeBytes = manifest.timetableSizeBytes,
                maximumCompressedSizeBytes = manifest.maximumCompressedSizeBytes,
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
                expectedCompressedSizeBytes = manifest.towersSizeBytes,
                maximumCompressedSizeBytes = manifest.maximumCompressedSizeBytes,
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
                "Updated timetable.db; towers.db download or verification failed, so the previous tower map was kept."
            updatedTowers && timetableUpdateFailed ->
                "Updated towers.db; timetable.db download or verification failed, so the previous timetable was kept."
            updatedTimetable ->
                "Updated timetable.db to v${manifest.timetableVersion}."
            updatedTowers ->
                "Updated towers.db to v${manifest.towersVersion}."
            timetableUpdateFailed || towersUpdateFailed ->
                "A newer database was found, but download or integrity verification failed. Existing databases were kept."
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

    private fun fetchManifest(): DbManifest? {
        fetchManifestFrom(manifestUrl)?.let { return it }
        if (manifestUrl != LEGACY_MANIFEST_URL) {
            fetchManifestFrom(LEGACY_MANIFEST_URL)?.let { return it }
        }
        return null
    }

    private fun fetchManifestFrom(sourceUrl: String): DbManifest? {
        if (!SupabaseStorageContract.isAllowedManifestUrl(sourceUrl)) return null
        val isStorageManifest = sourceUrl == SupabaseStorageContract.STORAGE_MANIFEST_URL
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 8000
                requestMethod = "GET"
                // Storage resolves directly; only the fixed GitHub release URL needs CDN redirects.
                instanceFollowRedirects = !isStorageManifest
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val timetableVersion = json.getInt("timetable_version")
            val towersVersion = json.getInt("towers_version")
            if (timetableVersion <= 0 || towersVersion <= 0) return null

            val timetableSha = json.optString("timetable_sha256")
            val towersSha = json.optString("towers_sha256")
            if (!timetableSha.matches(Regex("(?i)^[a-f0-9]{64}$")) ||
                !towersSha.matches(Regex("(?i)^[a-f0-9]{64}$"))
            ) return null

            val timetableSize = json.optLong("timetable_size_bytes", -1L)
                .takeIf { it > 0L }
                ?: return null
            val towersSize = json.optLong("towers_size_bytes", -1L)
                .takeIf { it > 0L }
                ?: return null

            val timetableUrl: String
            val towersUrl: String
            val maximumSize: Long?
            if (isStorageManifest) {
                if (json.optInt("schema_version", 0) != 2) return null
                if (timetableSize > SupabaseStorageContract.MAX_SINGLE_FILE_BYTES ||
                    towersSize > SupabaseStorageContract.MAX_SINGLE_FILE_BYTES
                ) return null
                timetableUrl = json.getString("timetable_url")
                towersUrl = json.getString("towers_url")
                if (!SupabaseStorageContract.isAllowedDatabaseUrl(
                        timetableUrl, "timetable", timetableVersion, timetableSha
                    ) ||
                    !SupabaseStorageContract.isAllowedDatabaseUrl(
                        towersUrl, "towers", towersVersion, towersSha
                    )
                ) return null
                maximumSize = SupabaseStorageContract.MAX_SINGLE_FILE_BYTES
            } else {
                // Legacy release assets are deliberately fixed; ignore any URL
                // fields in the older manifest rather than trusting redirects.
                timetableUrl = "$DEFAULT_RELEASE_ASSET_BASE_URL/timetable.db.gz"
                towersUrl = "$DEFAULT_RELEASE_ASSET_BASE_URL/towers.db.gz"
                maximumSize = null
            }

            DbManifest(
                timetableVersion = timetableVersion,
                timetableUrl = timetableUrl,
                towersVersion = towersVersion,
                towersUrl = towersUrl,
                generatedAtUtc = json.optString("generated_at_utc")
                    .takeIf { it.isNotBlank() && it != "null" },
                timetableSha256 = timetableSha,
                towersSha256 = towersSha,
                timetableSizeBytes = timetableSize,
                towersSizeBytes = towersSize,
                maximumCompressedSizeBytes = maximumSize
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun downloadAndSwapDatabase(
        fileUrl: String,
        dbName: String,
        expectedCompressedSha256: String? = null,
        expectedCompressedSizeBytes: Long? = null,
        maximumCompressedSizeBytes: Long? = null,
        onBeforeSwap: () -> Unit
    ): Boolean {
        val targetFile = context.getDatabasePath(dbName)
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "$dbName.tmp")
        val tempGzipFile = File(targetFile.parentFile, "$dbName.download.gz")
        val backupFile = File(targetFile.parentFile, "$dbName.bak")

        return try {
            val downloadUri = URL(fileUrl)
            val allowGitHubCdnRedirect = downloadUri.host.equals("github.com", ignoreCase = true) &&
                downloadUri.path.startsWith(
                    "/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/"
                )
            val conn = (downloadUri.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = allowGitHubCdnRedirect
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return false
                val contentLength = conn.contentLengthLong
                if (maximumCompressedSizeBytes != null &&
                    contentLength > maximumCompressedSizeBytes
                ) return false

                var downloadedBytes = 0L
                FileOutputStream(tempGzipFile).use { out ->
                    conn.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            downloadedBytes += read
                            if (maximumCompressedSizeBytes != null &&
                                downloadedBytes > maximumCompressedSizeBytes
                            ) throw IOException("Compressed database exceeds the Storage file-size limit.")
                            out.write(buffer, 0, read)
                        }
                        out.fd.sync()
                    }
                }
                if (expectedCompressedSizeBytes != null &&
                    downloadedBytes != expectedCompressedSizeBytes
                ) return false
            } finally {
                conn.disconnect()
            }

            if (!tempGzipFile.isFile || tempGzipFile.length() == 0L) return false
            if (!expectedCompressedSha256.isNullOrBlank()) {
                val actualSha = sha256(tempGzipFile)
                if (!actualSha.equals(expectedCompressedSha256, ignoreCase = true)) return false
            }

            GZIPInputStream(BufferedInputStream(tempGzipFile.inputStream())).use { gzipIn ->
                FileOutputStream(tempFile).use { out ->
                    gzipIn.copyTo(out, bufferSize = 8192)
                    out.fd.sync()
                }
            }
            tempGzipFile.delete()

            if (!tempFile.isFile || tempFile.length() < SQLITE_HEADER.size.toLong()) return false
            val hasSqliteHeader = tempFile.inputStream().use { input ->
                val header = ByteArray(SQLITE_HEADER.size)
                var offset = 0
                while (offset < header.size) {
                    val read = input.read(header, offset, header.size - offset)
                    if (read < 0) break
                    offset += read
                }
                offset == header.size && header.contentEquals(SQLITE_HEADER)
            }
            if (!hasSqliteHeader) return false

            onBeforeSwap()
            File("${targetFile.path}-wal").delete()
            File("${targetFile.path}-shm").delete()

            if (backupFile.exists() && !backupFile.delete()) {
                throw IOException("Could not remove stale backup for $dbName.")
            }
            val hadTarget = targetFile.exists()
            if (hadTarget && !targetFile.renameTo(backupFile)) {
                throw IOException("Could not back up existing $dbName before refresh.")
            }

            if (tempFile.renameTo(targetFile)) {
                backupFile.delete()
                true
            } else {
                if (backupFile.exists()) backupFile.renameTo(targetFile)
                false
            }
        } catch (_: Exception) {
            if (!targetFile.exists() && backupFile.exists()) backupFile.renameTo(targetFile)
            false
        } finally {
            tempFile.delete()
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

    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
}
