package com.findyourtrain.app.core.enrichment

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

data class SignedUnknownTrainPayload(
    val payload: ByteArray,
    val signature: ByteArray
)

/**
 * Optional JSON API client. It only sends a list of unknown train numbers; no PNR, location,
 * cell identifiers, or journey history is transmitted. The URL must be HTTPS.
 */
interface UnknownTrainEnrichmentService {
    suspend fun fetchVerifiedSchedules(
        trainNumbers: List<Int>,
        endpoint: String,
        apiKey: String
    ): SignedUnknownTrainPayload
}

class HttpsUnknownTrainEnrichmentService : UnknownTrainEnrichmentService {
    override suspend fun fetchVerifiedSchedules(
        trainNumbers: List<Int>,
        endpoint: String,
        apiKey: String
    ): SignedUnknownTrainPayload {
        require(endpoint.startsWith("https://", ignoreCase = true)) {
            "Unknown-train enrichment requires an HTTPS endpoint."
        }
        require(apiKey.isNotBlank()) { "Unknown-train enrichment API key is not configured." }
        require(trainNumbers.isNotEmpty() && trainNumbers.size <= 50) {
            "Enrichment request must contain 1..50 train numbers."
        }
        val connection = (URL(endpoint).openConnection() as? HttpsURLConnection)
            ?: throw IOException("Configured endpoint is not HTTPS.")
        return try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-API-Key", apiKey)
            val request = JSONObject()
                .put("schema_version", 1)
                .put("train_numbers", JSONArray(trainNumbers))
                .toString()
                .toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(request) }
            if (connection.responseCode !in 200..299) {
                throw IOException("Enrichment endpoint returned HTTP ${connection.responseCode}.")
            }
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_ENVELOPE_BYTES) {
                        throw IOException("Enrichment response exceeds the configured size limit.")
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val envelope = JSONObject(String(bytes, Charsets.UTF_8))
            SignedUnknownTrainPayload(
                payload = android.util.Base64.decode(
                    envelope.getString("payload_base64"), android.util.Base64.DEFAULT
                ),
                signature = android.util.Base64.decode(
                    envelope.getString("signature_base64"), android.util.Base64.DEFAULT
                )
            )
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val MAX_ENVELOPE_BYTES = 9 * 1024 * 1024
    }
}
