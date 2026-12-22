package com.findyourtrain.app.core.sync

import com.findyourtrain.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class CrowdsourcedPosition(
    val latitude: Double,
    val longitude: Double,
    val reportedAtMs: Long
)

/**
 * Lightweight zero-dependency Supabase Free sync helper.
 *
 * PRIVACY GUARANTEE:
 * - Uses only the client-safe Supabase publishable key generated into BuildConfig.
 * - Handles opt-in cell pings and manual/platform reports.
 * - Optional GPS coordinates are attached to train_pings only when the rider
 *   explicitly enables Share live status for the active train.
 * - NEVER accepts, reads, serializes, or transmits user_data.db, saved PNRs,
 *   or recent searches.
 * - Safely no-ops when offline or when SUPABASE_URL / SUPABASE_ANON_KEY are blank.
 */
class SupabaseSyncClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL,
    private val publishableKey: String = BuildConfig.SUPABASE_ANON_KEY
) {
    val isConfigured: Boolean
        get() = supabaseUrl.trim().startsWith("https://", ignoreCase = true) &&
            publishableKey.isNotBlank()

    suspend fun sendOptInCellPing(
        trainNo: Int,
        cid: Int,
        lac: Int,
        mnc: Int? = null,
        latitude: Double? = null,
        longitude: Double? = null
    ): Boolean {
        if ((latitude == null) != (longitude == null)) return false
        if (latitude != null && (!latitude.isFinite() || latitude !in -90.0..90.0)) return false
        if (longitude != null && (!longitude.isFinite() || longitude !in -180.0..180.0)) return false

        return postJson(
            path = "/rest/v1/train_pings",
            body = JSONObject().apply {
                put("train_no", trainNo)
                put("cid", cid)
                put("lac", lac)
                if (mnc != null) put("mnc", mnc)
                if (latitude != null && longitude != null) {
                    put("lat", latitude)
                    put("lon", longitude)
                }
            }
        )
    }

    /** Fetches the newest recent, explicitly shared coordinate for this train. No PNR data is queried. */
    suspend fun fetchLatestCrowdsourcedPosition(
        trainNo: Int,
        sinceMs: Long
    ): CrowdsourcedPosition? = withContext(Dispatchers.IO) {
        if (!isConfigured || trainNo <= 0) return@withContext null
        var conn: HttpURLConnection? = null
        try {
            val since = URLEncoder.encode(Instant.ofEpochMilli(sinceMs).toString(), "UTF-8")
            val query = "select=lat,lon,reported_at&train_no=eq.$trainNo" +
                "&lat=not.is.null&lon=not.is.null&reported_at=gte.$since" +
                "&order=reported_at.desc&limit=1"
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
                Instant.parse(row.getString("reported_at")).toEpochMilli()
            }.getOrNull() ?: return@withContext null
            if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
                !longitude.isFinite() || longitude !in -180.0..180.0
            ) return@withContext null
            CrowdsourcedPosition(latitude, longitude, reportedAt)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun sendManualReport(
        trainNo: Int,
        stationCode: String,
        eventType: String // "ARRIVED" or "DEPARTED"
    ): Boolean {
        val normalized = eventType.uppercase()
        if (normalized != "ARRIVED" && normalized != "DEPARTED") return false
        return postJson(
            path = "/rest/v1/manual_reports",
            body = JSONObject().apply {
                put("train_no", trainNo)
                put("station_code", stationCode.uppercase().take(6))
                put("event_type", normalized)
            }
        )
    }

    suspend fun submitPlatformReport(
        trainNo: Int,
        stationCode: String,
        platformNo: String,
        anonymousSessionHash: String
    ): Boolean = postJson(
        path = "/rest/v1/rpc/submit_platform_report",
        body = JSONObject().apply {
            put("p_train_no", trainNo)
            put("p_station_code", stationCode.uppercase().take(6))
            put("p_platform_no", platformNo.uppercase().take(6))
            put("p_reporter_hash", anonymousSessionHash.take(64))
        }
    )

    private suspend fun postJson(path: String, body: JSONObject): Boolean =
        withContext(Dispatchers.IO) {
            if (!isConfigured) return@withContext false
            var conn: HttpURLConnection? = null
            try {
                val url = URL("${supabaseUrl.trimEnd('/')}$path")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    // sb_publishable_... values are API keys, not JWTs. Send only
                    // the apikey header; Authorization is reserved for user access tokens.
                    setRequestProperty("apikey", publishableKey.trim())
                    setRequestProperty("Prefer", "return=minimal")
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }
                conn.responseCode in 200..299
            } catch (_: Exception) {
                false
            } finally {
                conn?.disconnect()
            }
        }
}
