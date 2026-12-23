package com.findyourtrain.app.core.updater

import android.content.Context
import com.findyourtrain.app.data.towers.cache.VerifiedTowerCacheDatabase
import com.findyourtrain.app.data.towers.cache.VerifiedTowerCacheEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.GZIPInputStream

/**
 * Refreshes a compressed public verified_towers snapshot into an independent
 * Room cache. It never opens or replaces towers.db or user_data.db.
 *
 * Snapshot manifest fields: verified_towers_snapshot_version,
 * verified_towers_snapshot_sha256, verified_towers_snapshot_size_bytes,
 * and optional verified_towers_snapshot_url.
 */
class VerifiedTowersSnapshotUpdater(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        val manifest = fetchSnapshotManifest() ?: return@withContext false
        val version = manifest.optInt("verified_towers_snapshot_version", 0)
        val sha = manifest.optString("verified_towers_snapshot_sha256")
        val size = manifest.optLong("verified_towers_snapshot_size_bytes", -1L)
        if (version <= 0 ||
            size !in 1L..SupabaseStorageContract.MAX_VERIFIED_TOWERS_SNAPSHOT_BYTES ||
            !sha.matches(Regex("(?i)^[a-f0-9]{64}$"))
        ) return@withContext false

        val currentVersion = prefs.getInt(KEY_VERSION, 0)
        val currentSha = prefs.getString(KEY_SHA256, null)
        val localCacheHasRows = runCatching {
            VerifiedTowerCacheDatabase.getInstance(appContext).dao().count() > 0
        }.getOrDefault(false)
        val alreadyCurrent = currentVersion == version && currentSha.equals(sha, ignoreCase = true)
        if (alreadyCurrent && localCacheHasRows &&
            isCacheFresh(KEY_DATA_CONTROL, KEY_DATA_FETCHED_AT)
        ) {
            return@withContext false
        }

        val optionalUrl = manifest.optString("verified_towers_snapshot_url")
            .takeIf { it.isNotBlank() && it != "null" }
        val sources = buildList {
            if (optionalUrl != null &&
                SupabaseStorageContract.isAllowedVerifiedTowerSnapshotUrl(optionalUrl, version, sha)
            ) add(optionalUrl)
            add(SupabaseStorageContract.verifiedTowerSnapshotStorageUrl(version, sha))
            add(SupabaseStorageContract.LEGACY_VERIFIED_TOWERS_RELEASE_URL)
            add(SupabaseStorageContract.GITHUB_PAGES_VERIFIED_TOWERS_URL)
        }.distinct().filter {
            SupabaseStorageContract.isAllowedVerifiedTowerSnapshotUrl(it, version, sha)
        }

        for (source in sources) {
            when (val download = downloadSnapshot(
                source, sha, size, allowNotModified = alreadyCurrent && localCacheHasRows
            )) {
                SnapshotDownload.NotModified -> {
                    if (alreadyCurrent) return@withContext false
                }
                is SnapshotDownload.Bytes -> {
                    val rows = parseSnapshot(download.value) ?: continue
                    if (rows.isEmpty()) continue
                    VerifiedTowerCacheDatabase.getInstance(appContext).dao().replaceSnapshot(rows)
                    prefs.edit()
                        .putInt(KEY_VERSION, version)
                        .putString(KEY_SHA256, sha.lowercase())
                        .apply()
                    return@withContext true
                }
                null -> Unit
            }
        }
        false
    }

    private fun fetchSnapshotManifest(): JSONObject? {
        val sources = listOf(
            SupabaseStorageContract.STORAGE_MANIFEST_URL,
            SupabaseStorageContract.LEGACY_MANIFEST_URL,
            SupabaseStorageContract.RELEASE_SNAPSHOT_MANIFEST_URL,
            SupabaseStorageContract.GITHUB_PAGES_SNAPSHOT_MANIFEST_URL
        )
        for (source in sources) {
            val parsed = fetchJson(source) ?: continue
            if (parsed.optInt("verified_towers_snapshot_version", 0) > 0) return parsed
        }
        return null
    }

    private fun fetchJson(sourceUrl: String): JSONObject? {
        if (!SupabaseStorageContract.isAllowedSnapshotManifestUrl(sourceUrl)) return null
        val token = sourceUrl.hashCode().toUInt().toString(16)
        val jsonKey = "manifest_json_" + token
        val etagKey = "manifest_etag_" + token
        val controlKey = "manifest_control_" + token
        val fetchedKey = "manifest_fetched_" + token
        val cached = prefs.getString(jsonKey, null)
        if (cached != null && isCacheFresh(controlKey, fetchedKey)) {
            return runCatching { JSONObject(cached) }.getOrNull()
        }

        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 8000
                requestMethod = "GET"
                instanceFollowRedirects =
                    sourceUrl == SupabaseStorageContract.LEGACY_MANIFEST_URL ||
                    sourceUrl == SupabaseStorageContract.RELEASE_SNAPSHOT_MANIFEST_URL
                setRequestProperty("Cache-Control", "no-cache")
                prefs.getString(etagKey, null)?.let { setRequestProperty("If-None-Match", it) }
            }
            when (connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> cached?.let {
                    prefs.edit().putLong(fetchedKey, System.currentTimeMillis()).apply()
                    runCatching { JSONObject(it) }.getOrNull()
                }
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val parsed = JSONObject(body)
                    prefs.edit()
                        .putString(jsonKey, body)
                        .putString(etagKey, connection.getHeaderField("ETag"))
                        .putString(controlKey, connection.getHeaderField("Cache-Control") ?: "")
                        .putLong(fetchedKey, System.currentTimeMillis())
                        .apply()
                    parsed
                }
                else -> cached?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        } catch (_: Exception) {
            cached?.let { runCatching { JSONObject(it) }.getOrNull() }
        } finally {
            connection?.disconnect()
        }
    }

    private sealed class SnapshotDownload {
        data class Bytes(val value: ByteArray) : SnapshotDownload()
        data object NotModified : SnapshotDownload()
    }

    private fun downloadSnapshot(
        sourceUrl: String,
        expectedSha256: String,
        expectedSize: Long,
        allowNotModified: Boolean
    ): SnapshotDownload? {
        val token = sourceUrl.hashCode().toUInt().toString(16)
        val etagKey = "snapshot_etag_" + token
        val controlKey = KEY_DATA_CONTROL
        val fetchedKey = KEY_DATA_FETCHED_AT
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                requestMethod = "GET"
                instanceFollowRedirects =
                    sourceUrl == SupabaseStorageContract.LEGACY_VERIFIED_TOWERS_RELEASE_URL
                setRequestProperty("Cache-Control", "no-cache")
                if (allowNotModified) {
                    prefs.getString(etagKey, null)?.let { setRequestProperty("If-None-Match", it) }
                }
            }
            when (connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> {
                    prefs.edit().putLong(fetchedKey, System.currentTimeMillis()).apply()
                    SnapshotDownload.NotModified
                }
                HttpURLConnection.HTTP_OK -> {
                    if (connection.contentLengthLong > SupabaseStorageContract.MAX_VERIFIED_TOWERS_SNAPSHOT_BYTES) {
                        return null
                    }
                    val output = ByteArrayOutputStream()
                    var received = 0L
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > SupabaseStorageContract.MAX_VERIFIED_TOWERS_SNAPSHOT_BYTES) return null
                            output.write(buffer, 0, count)
                        }
                    }
                    if (received != expectedSize) return null
                    val compressed = output.toByteArray()
                    if (!sha256(compressed).equals(expectedSha256, ignoreCase = true)) return null
                    prefs.edit()
                        .putString(etagKey, connection.getHeaderField("ETag"))
                        .putString(controlKey, connection.getHeaderField("Cache-Control") ?: "")
                        .putLong(fetchedKey, System.currentTimeMillis())
                        .apply()
                    SnapshotDownload.Bytes(compressed)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseSnapshot(compressed: ByteArray): List<VerifiedTowerCacheEntity>? {
        return try {
        val json = GZIPInputStream(compressed.inputStream()).use { gzip ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            var expanded = 0
            while (true) {
                val count = gzip.read(buffer)
                if (count < 0) break
                expanded += count
                if (expanded > MAX_UNCOMPRESSED_BYTES) return null
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        }
        val root = JSONObject(json)
        if (root.optInt("schema_version", 0) != SNAPSHOT_SCHEMA_VERSION) return null
        val rows = root.optJSONArray("verified_towers") ?: root.optJSONArray("towers") ?: return null
        buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                if (row.isNull("mnc") || row.isNull("lat") || row.isNull("lon")) continue
                val cid = row.optLong("cid", -1L)
                val lac = row.optInt("lac", -1)
                val mnc = row.optInt("mnc", -1)
                val latitude = row.optDouble("lat", Double.NaN)
                val longitude = row.optDouble("lon", Double.NaN)
                val sampleCount = row.optInt("sample_count", 0)
                val lastSeen = parseLastSeen(row)
                if (cid < 0L || lac < 0 || mnc !in 0..999 ||
                    !latitude.isFinite() || latitude !in -90.0..90.0 ||
                    !longitude.isFinite() || longitude !in -180.0..180.0 ||
                    sampleCount <= 0 || lastSeen <= 0L
                ) continue
                add(
                    VerifiedTowerCacheEntity(
                        cid = cid,
                        lac = lac,
                        mnc = mnc,
                        latitude = latitude,
                        longitude = longitude,
                        sampleCount = sampleCount,
                        lastSeenEpoch = lastSeen
                    )
                )
            }
        }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseLastSeen(row: JSONObject): Long {
        if (!row.isNull("last_seen_epoch")) {
            val value = row.optLong("last_seen_epoch", 0L)
            return if (value > 10_000_000_000L) value / 1000L else value
        }
        val value = row.optString("last_seen").takeIf { it.isNotBlank() && it != "null" } ?: return 0L
        return value.toLongOrNull() ?: runCatching { Instant.parse(value).epochSecond }.getOrDefault(0L)
    }

    private fun isCacheFresh(controlKey: String, fetchedKey: String): Boolean {
        val control = prefs.getString(controlKey, null) ?: return false
        val maxAge = Regex("max-age\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(control)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return false
        val fetchedAt = prefs.getLong(fetchedKey, 0L)
        return maxAge > 0L && fetchedAt > 0L &&
            System.currentTimeMillis() - fetchedAt < maxAge * 1000L
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }

    companion object {
        private const val PREFS_NAME = "verified_tower_snapshot"
        private const val KEY_VERSION = "snapshot_version"
        private const val KEY_SHA256 = "snapshot_sha256"
        private const val KEY_DATA_CONTROL = "snapshot_cache_control"
        private const val KEY_DATA_FETCHED_AT = "snapshot_fetched_at"
        private const val SNAPSHOT_SCHEMA_VERSION = 1
        private const val MAX_UNCOMPRESSED_BYTES = 200 * 1024 * 1024
    }
}
