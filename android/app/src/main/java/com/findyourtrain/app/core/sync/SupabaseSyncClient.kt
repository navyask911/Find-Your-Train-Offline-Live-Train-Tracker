package com.findyourtrain.app.core.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lightweight zero-dependency Supabase Free sync helper.
 *
 * PRIVACY GUARANTEE:
 * - Strictly handles anonymized opt-in cell pings `(cid, lac, mnc, train_no)`,
 *   manual `ARRIVED`/`DEPARTED` reports, and 1-tap platform confirmations.
 * - NEVER accepts, serializes, or transmits PNR numbers or GPS coordinates.
 * - Safely no-ops when offline or when SUPABASE_URL / SUPABASE_ANON_KEY are blank.
 */
class SupabaseSyncClient(
    private val supabaseUrl: String = DEFAULT_SUPABASE_URL,
    private val anonKey: String = DEFAULT_SUPABASE_ANON_KEY
) {
    companion object {
        // Configure once from BuildConfig or local.properties before release
        const val DEFAULT_SUPABASE_URL = ""
        const val DEFAULT_SUPABASE_ANON_KEY = ""
    }

    val isConfigured: Boolean
        get() = supabaseUrl.startsWith("https://") && anonKey.isNotBlank()

    suspend fun sendOptInCellPing(
        trainNo: Int,
        cid: Int,
        lac: Int,
        mnc: Int? = null
    ): Boolean = postJson(
        path = "/rest/v1/train_pings",
        body = JSONObject().apply {
            put("train_no", trainNo)
            put("cid", cid)
            put("lac", lac)
            if (mnc != null) put("mnc", mnc)
        }
    )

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
                    setRequestProperty("apikey", anonKey)
                    setRequestProperty("Authorization", "Bearer $anonKey")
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
