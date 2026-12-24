package com.findyourtrain.app.core.sync

import android.content.Context
import android.util.Base64
import com.findyourtrain.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class CrowdsourcedPosition(
    val latitude: Double,
    val longitude: Double,
    val reportedAtMs: Long
)

data class RecentPlatformReport(
    val platformNo: String,
    val reportCount: Int,
    val lastReportedAtMs: Long
)

data class PlatformReportSubmission(
    val promoted: Boolean,
    val platformNo: String,
    val count: Int
)

/**
 * Resolve the current platform consensus using aggregate-only RPC rows.
 * The strongest qualifying count wins; the newest report breaks a tie.
 * Raw platform_reports rows and reporter hashes are never queried.
 */
fun selectPlatformConsensus(
    reports: List<RecentPlatformReport>
): RecentPlatformReport? = reports.asSequence()
    .filter {
        it.reportCount >= 3 &&
            SupabaseApiContract.normalizePlatformNumber(it.platformNo) != null
    }
    .maxWithOrNull(
        compareBy<RecentPlatformReport> { it.reportCount }
            .thenBy { it.lastReportedAtMs }
    )

private val PING_RATE_LIMIT_TOKEN_PATTERN = Regex("^[a-fA-F0-9]{64}$")

/**
 * Lightweight Supabase REST/RPC client for the single Find Your Train project.
 *
 * LIVE DATABASE CONTRACT:
 * - train_no is text in the hosted project.
 * - train_pings timestamps use created_at.
 * - manual_reports requires status_note (ARRIVED / DEPARTED).
 * - platform_reports is never read or written directly by this client;
 *   submissions and reads go through narrowly scoped RPCs.
 *
 * PRIVACY GUARANTEE:
 * - Uses only the project-specific client-safe sb_publishable key.
 * - Optional GPS coordinates are attached only to an explicitly opted-in ping.
 * - The daily platform reporter token is random-salt-derived, rotates daily,
 *   and is not a hardware/device identifier.
 * - NEVER accepts, reads, serializes, or transmits user_data.db, saved PNRs,
 *   saved journeys, or recent searches.
 * - Safely no-ops when offline or when build configuration is unavailable.
 */
class SupabaseSyncClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL,
    private val publishableKey: String = BuildConfig.SUPABASE_ANON_KEY
) {
    val isConfigured: Boolean
        get() = SupabaseApiContract.isExpectedProjectUrl(supabaseUrl) &&
            SupabaseApiContract.isPublishableKey(publishableKey)

    /**
     * Uploads a compact gzip batch through the rate-limited Edge Function only.
     * If the function is unavailable or rejects the request, return false so
     * WorkManager retries the bounded local outbox. There is deliberately no
     * direct PostgREST RPC fallback that could bypass server-side throttling.
     */
    suspend fun sendTrainPingBatch(
        batch: EncodedTrainPingBatch,
        pingRateLimitToken: String
    ): Boolean = withContext(Dispatchers.IO) {
            if (!isConfigured || !PING_RATE_LIMIT_TOKEN_PATTERN.matches(pingRateLimitToken)) {
                return@withContext false
            }
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(supabaseUrl.trimEnd('/') + "/functions/v1/submit-train-pings-batch")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 7000
                    readTimeout = 12000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Content-Encoding", "gzip")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("apikey", publishableKey.trim())
                    setRequestProperty("x-ping-rate-limit-token", pingRateLimitToken)
                    setRequestProperty("Prefer", "return=minimal")
                    setFixedLengthStreamingMode(batch.gzipBody.size)
                }
                connection.outputStream.use { it.write(batch.gzipBody) }
                connection.responseCode in 200..299
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            } finally {
                connection?.disconnect()
            }
        }

    /** Fetch the newest recent, explicitly shared coordinate for a train. */
    suspend fun fetchLatestCrowdsourcedPosition(
        trainNo: Int,
        sinceMs: Long
    ): CrowdsourcedPosition? = withContext(Dispatchers.IO) {
        val trainNoText = SupabaseApiContract.normalizeTrainNumber(trainNo)
            ?: return@withContext null
        if (!isConfigured) return@withContext null

        var conn: HttpURLConnection? = null
        try {
            val since = URLEncoder.encode(Instant.ofEpochMilli(sinceMs).toString(), "UTF-8")
            val timestamp = SupabaseApiContract.TRAIN_PINGS_TIMESTAMP_COLUMN
            val query = "select=lat,lon,$timestamp&train_no=eq.$trainNoText" +
                "&lat=not.is.null&lon=not.is.null&$timestamp=gte.$since" +
                "&order=$timestamp.desc&limit=1"
            conn = (URL("${supabaseUrl.trimEnd('/')}/rest/v1/train_pings?$query")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("apikey", publishableKey.trim())
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val rows = JSONArray(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            if (rows.length() == 0) return@withContext null
            val row = rows.getJSONObject(0)
            val latitude = row.optDouble("lat", Double.NaN)
            val longitude = row.optDouble("lon", Double.NaN)
            val reportedAt = runCatching {
                Instant.parse(row.getString(timestamp)).toEpochMilli()
            }.getOrNull() ?: return@withContext null
            if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
                !longitude.isFinite() || longitude !in -180.0..180.0
            ) return@withContext null
            CrowdsourcedPosition(latitude, longitude, reportedAt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * The live table retains its legacy status_note column. Store the validated
     * event label there instead of posting the non-existent event_type column.
     */
    suspend fun sendManualReport(
        trainNo: Int,
        stationCode: String,
        eventType: String
    ): Boolean {
        val trainNoText = SupabaseApiContract.normalizeTrainNumber(trainNo) ?: return false
        val normalizedStation = SupabaseApiContract.normalizeStationCode(stationCode) ?: return false
        val normalizedEvent = SupabaseApiContract.normalizeEventType(eventType) ?: return false
        return postJson(
            path = "/rest/v1/manual_reports",
            body = JSONObject().apply {
                put("train_no", trainNoText)
                put("station_code", normalizedStation)
                put(SupabaseApiContract.MANUAL_REPORT_STATUS_COLUMN, normalizedEvent)
            }
        )
    }

    /**
     * Returns a daily-rotating, random-salt-derived token used only for the
     * Edge Function's in-memory per-install rate window. It has a separate
     * private salt from platform reporting, is not a hardware ID, and is not
     * included in the RPC payload or stored server-side.
     */
    fun dailyPingRateLimitToken(context: Context): String {
        val preferences = context.applicationContext.getSharedPreferences(
            "train_ping_rate_limit_identity",
            Context.MODE_PRIVATE
        )
        val localSalt = preferences.getString("salt", null) ?: run {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            Base64.encodeToString(bytes, Base64.NO_WRAP).also { generated ->
                preferences.edit().putString("salt", generated).apply()
            }
        }
        val dailyInput = "$localSalt:${LocalDate.now(ZoneOffset.UTC)}:train-ping-rate-limit"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(dailyInput.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    /**
     * Returns a daily-rotating, random-salt-derived report token. The salt is
     * app-generated and stored in private preferences; no hardware ID or
     * personal information is read or transmitted.
     */
    fun dailyReporterHash(context: Context): String {
        val preferences = context.applicationContext.getSharedPreferences(
            "platform_report_identity",
            Context.MODE_PRIVATE
        )
        val localSalt = preferences.getString("salt", null) ?: run {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            Base64.encodeToString(bytes, Base64.NO_WRAP).also { generated ->
                preferences.edit().putString("salt", generated).apply()
            }
        }
        val dailyInput = "$localSalt:${LocalDate.now(ZoneOffset.UTC)}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(dailyInput.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    /** Reads only grouped counts from the aggregate RPC; raw hashes are never selected. */
    suspend fun fetchRecentPlatformReports(
        trainNo: Int,
        stationCode: String
    ): List<RecentPlatformReport>? {
        val trainNoText = SupabaseApiContract.normalizeTrainNumber(trainNo) ?: return null
        val normalizedStation = SupabaseApiContract.normalizeStationCode(stationCode) ?: return null
        if (!isConfigured) return null

        val response = postJsonForResponse(
            path = "/rest/v1/rpc/get_recent_platform_reports",
            body = JSONObject().apply {
                put("p_train_no", trainNoText)
                put("p_station_code", normalizedStation)
            }
        ) ?: return null
        return runCatching {
            val rows = JSONArray(response)
            buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    val platformNo = row.optString("platform_no").trim()
                    val reportCount = row.optInt("report_count", 0)
                    if (platformNo.isNotEmpty() && reportCount > 0) {
                        val reportedAtMs = runCatching {
                            Instant.parse(row.getString("last_reported_at")).toEpochMilli()
                        }.getOrDefault(0L)
                        add(RecentPlatformReport(platformNo, reportCount, reportedAtMs))
                    }
                }
            }
        }.getOrNull()
    }

    /** Sends a platform vote through the RPC; never accesses the raw table directly. */
    suspend fun submitPlatformReport(
        trainNo: Int,
        stationCode: String,
        platformNo: String,
        anonymousSessionHash: String
    ): PlatformReportSubmission? {
        val trainNoText = SupabaseApiContract.normalizeTrainNumber(trainNo) ?: return null
        val normalizedStation = SupabaseApiContract.normalizeStationCode(stationCode) ?: return null
        val normalizedPlatform = SupabaseApiContract.normalizePlatformNumber(platformNo) ?: return null
        if (!isConfigured || !SupabaseApiContract.isReporterHash(anonymousSessionHash)) return null

        val response = postJsonForResponse(
            path = "/rest/v1/rpc/submit_platform_report",
            body = JSONObject().apply {
                put("p_train_no", trainNoText)
                put("p_station_code", normalizedStation)
                put("p_platform_no", normalizedPlatform)
                put("p_reporter_hash", anonymousSessionHash)
            }
        ) ?: return null
        return runCatching {
            val result = if (response.trimStart().startsWith("[")) {
                JSONArray(response).optJSONObject(0) ?: JSONObject()
            } else {
                JSONObject(response)
            }
            val returnedPlatform = result.optString("platform_no", normalizedPlatform).trim()
            if (returnedPlatform.isEmpty()) return@runCatching null
            PlatformReportSubmission(
                promoted = result.optBoolean("promoted", false),
                platformNo = returnedPlatform,
                count = result.optInt("count", 0).coerceAtLeast(0)
            )
        }.getOrNull()
    }

    private suspend fun postJsonForResponse(path: String, body: JSONObject): String? =
        withContext(Dispatchers.IO) {
            if (!isConfigured) return@withContext null
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("${supabaseUrl.trimEnd('/')}$path")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("apikey", publishableKey.trim())
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }
                if (conn.responseCode !in 200..299) return@withContext null
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }

    private suspend fun postJson(path: String, body: JSONObject): Boolean =
        withContext(Dispatchers.IO) {
            if (!isConfigured) return@withContext false
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("${supabaseUrl.trimEnd('/')}$path")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    // sb_publishable_... is an API key, not a JWT. Do not add a
                    // bearer token or embed any privileged server credential.
                    setRequestProperty("apikey", publishableKey.trim())
                    setRequestProperty("Prefer", "return=minimal")
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }
                conn.responseCode in 200..299
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            } finally {
                conn?.disconnect()
            }
        }
}
