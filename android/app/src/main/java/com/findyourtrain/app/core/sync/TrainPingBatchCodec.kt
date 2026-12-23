package com.findyourtrain.app.core.sync

import com.findyourtrain.app.data.pings.TrainPingOutboxEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class EncodedTrainPingBatch(
    val batchId: String,
    val json: String,
    val gzipBody: ByteArray,
    val rowIds: List<Long>
)

data class DecodedTrainPing(
    val trainNo: String,
    val cid: Int,
    val lac: Int,
    val mnc: Int,
    val observedAtMs: Long,
    val latitudeE4: Int?,
    val longitudeE4: Int?
)

/** v1 compact arrays; group metadata is sent once per (train_no,mnc,lac). */
object TrainPingBatchCodec {
    const val VERSION = 1
    const val MAX_ROWS_PER_BATCH = 100

    fun encode(rows: List<TrainPingOutboxEntity>): EncodedTrainPingBatch {
        require(rows.isNotEmpty()) { "A train-ping batch must not be empty." }
        require(rows.size <= MAX_ROWS_PER_BATCH) { "Train-ping batch exceeds the row cap." }
        require(rows.all {
            it.mnc in 0..999 &&
                it.trainNo.matches(Regex("^[0-9]{1,5}$")) &&
                (it.latitudeE4 == null) == (it.longitudeE4 == null)
        }) { "Batch contains invalid train number, MNC, or coordinate pair." }

        val orderedRows = rows.sortedBy { it.id }
        val identityMaterial = orderedRows.joinToString("|") { it.clientPingId }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identityMaterial.toByteArray(Charsets.UTF_8))
            .take(16).toByteArray()
        digest[6] = ((digest[6].toInt() and 0x0f) or 0x50).toByte()
        digest[8] = ((digest[8].toInt() and 0x3f) or 0x80).toByte()
        val hex = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val batchId = hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" +
            hex.substring(12, 16) + "-" + hex.substring(16, 20) + "-" + hex.substring(20, 32)

        val groups = JSONArray()
        orderedRows.groupBy { Triple(it.trainNo, it.mnc, it.lac) }
            .toSortedMap(compareBy<Triple<String, Int, Int>>({ it.first }, { it.second }, { it.third }))
            .forEach { (key, unsortedGroup) ->
                val groupRows = unsortedGroup.sortedWith(
                    compareBy<TrainPingOutboxEntity>({ it.observedAtMs }, { it.id })
                )
                val times = JSONArray()
                val cids = JSONArray()
                val positions = JSONArray()
                var previousLatitudeE4: Int? = null
                var previousLongitudeE4: Int? = null

                groupRows.forEach { row ->
                    times.put(row.observedAtMs)
                    cids.put(row.cid)
                    if (row.latitudeE4 == null || row.longitudeE4 == null) {
                        positions.put(JSONObject.NULL)
                        previousLatitudeE4 = null
                        previousLongitudeE4 = null
                    } else {
                        val pair = JSONArray()
                        if (previousLatitudeE4 == null || previousLongitudeE4 == null) {
                            pair.put(row.latitudeE4)
                            pair.put(row.longitudeE4)
                        } else {
                            pair.put(row.latitudeE4 - previousLatitudeE4)
                            pair.put(row.longitudeE4 - previousLongitudeE4)
                        }
                        positions.put(pair)
                        previousLatitudeE4 = row.latitudeE4
                        previousLongitudeE4 = row.longitudeE4
                    }
                }
                groups.put(
                    JSONObject()
                        .put("n", key.first)
                        .put("m", key.second)
                        .put("l", key.third)
                        .put("t", times)
                        .put("c", cids)
                        .put("p", positions)
                )
            }

        val json = JSONObject()
            .put("v", VERSION)
            .put("b", batchId)
            .put("g", groups)
            .toString()
        val compressed = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { it.write(json.toByteArray(Charsets.UTF_8)) }
            output.toByteArray()
        }
        return EncodedTrainPingBatch(batchId, json, compressed, orderedRows.map { it.id })
    }

    fun decodeGzip(gzipBody: ByteArray): List<DecodedTrainPing> {
        val json = GZIPInputStream(ByteArrayInputStream(gzipBody)).bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        val root = JSONObject(json)
        require(root.optInt("v", -1) == VERSION) { "Unsupported train-ping batch version." }
        val groups = root.getJSONArray("g")
        val decoded = ArrayList<DecodedTrainPing>()
        var totalRows = 0
        for (groupIndex in 0 until groups.length()) {
            val group = groups.getJSONObject(groupIndex)
            val times = group.getJSONArray("t")
            val cids = group.getJSONArray("c")
            val positions = group.getJSONArray("p")
            require(times.length() > 0)
            require(cids.length() == times.length() && positions.length() == times.length())
            totalRows += times.length()
            require(totalRows <= MAX_ROWS_PER_BATCH)
            val trainNo = group.getString("n")
            val mnc = group.getInt("m")
            val lac = group.getInt("l")
            require(trainNo.matches(Regex("^[0-9]{1,5}$")) && mnc in 0..999 && lac >= 0)

            var previousLatitudeE4: Int? = null
            var previousLongitudeE4: Int? = null
            for (index in 0 until times.length()) {
                val coordinate = positions.get(index)
                val latitudeE4: Int?
                val longitudeE4: Int?
                if (coordinate == JSONObject.NULL) {
                    latitudeE4 = null
                    longitudeE4 = null
                    previousLatitudeE4 = null
                    previousLongitudeE4 = null
                } else {
                    val pair = coordinate as JSONArray
                    require(pair.length() == 2)
                    val first = pair.getInt(0)
                    val second = pair.getInt(1)
                    latitudeE4 = if (previousLatitudeE4 == null) first else previousLatitudeE4 + first
                    longitudeE4 = if (previousLongitudeE4 == null) second else previousLongitudeE4 + second
                    require(latitudeE4 in -900_000..900_000 && longitudeE4 in -1_800_000..1_800_000)
                    previousLatitudeE4 = latitudeE4
                    previousLongitudeE4 = longitudeE4
                }
                decoded += DecodedTrainPing(
                    trainNo = trainNo,
                    cid = cids.getInt(index),
                    lac = lac,
                    mnc = mnc,
                    observedAtMs = times.getLong(index),
                    latitudeE4 = latitudeE4,
                    longitudeE4 = longitudeE4
                )
            }
        }
        return decoded
    }
}
