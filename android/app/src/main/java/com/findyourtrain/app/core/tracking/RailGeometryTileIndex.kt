package com.findyourtrain.app.core.tracking

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.floor

/**
 * Random-access reader for the compact HOT/OSM rail_corridor.bin asset.
 *
 * V1 starts with a 16-byte header and a directory. V2 keeps that header,
 * inserts a four-byte metadata length and a UTF-8 JSON provenance row, then
 * stores the same fixed-size directory and tile payloads.
 *
 * This class is platform-free. Android supplies the range reader through an
 * uncompressed AssetFileDescriptor; JVM tests use a file or in-memory reader.
 */
class RailGeometryTileIndex(
    private val readRange: (offset: Long, length: Int) -> ByteArray
) {
    private data class TileEntry(
        val offset: Long,
        val segmentCount: Int
    )

    private data class AssetHeader(
        val tileCount: Int,
        val directoryOffset: Long,
        val metadataJson: String
    )

    private val header: AssetHeader = readHeader()
    val metadataJson: String
        get() = header.metadataJson

    private val directory: Map<Int, TileEntry> = readDirectory(header)

    private val tileCache = object : LinkedHashMap<Int, List<RailSegment>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, List<RailSegment>>?): Boolean =
            size > MAX_CACHED_TILES
    }

    val tileCount: Int
        get() = directory.size

    /**
     * Read only the center 0.1° tile and its immediate neighbors.
     * A 3×3 neighborhood safely covers the 200 m corridor at tile boundaries.
     */
    @Synchronized
    fun matcherFor(
        latitude: Double,
        longitude: Double,
        neighborTiles: Int = 1
    ): RailMapMatcher? {
        if (!isValidIndiaCoordinate(latitude, longitude) || neighborTiles !in 0..2) return null

        val centerLatTile = floor(latitude * TILES_PER_DEGREE).toInt()
        val centerLonTile = floor(longitude * TILES_PER_DEGREE).toInt()
        val segmentsById = LinkedHashMap<Long, RailSegment>()

        for (latTile in (centerLatTile - neighborTiles)..(centerLatTile + neighborTiles)) {
            for (lonTile in (centerLonTile - neighborTiles)..(centerLonTile + neighborTiles)) {
                val tileId = tileId(latTile, lonTile)
                val entry = directory[tileId] ?: continue
                val tileSegments = tileCache[tileId] ?: readTile(entry).also {
                    tileCache[tileId] = it
                }
                tileSegments.forEach { segmentsById.putIfAbsent(it.id, it) }
            }
        }

        if (segmentsById.isEmpty()) return null
        return RailMapMatcher(segmentsById.values)
    }

    private fun readHeader(): AssetHeader {
        val headerBytes = readRange(0L, HEADER_BYTES)
        require(headerBytes.size == HEADER_BYTES) { "Truncated rail geometry header." }
        val headerBuffer = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(MAGIC.size)
        headerBuffer.get(magic)
        require(magic.contentEquals(MAGIC)) { "Unrecognized rail geometry asset." }

        val version = headerBuffer.int
        require(version in LEGACY_FORMAT_VERSION..FORMAT_VERSION) {
            "Unsupported rail geometry version: $version"
        }
        val count = headerBuffer.int
        require(count in 0..MAX_TILE_COUNT) { "Invalid rail geometry tile count: $count" }

        if (version == LEGACY_FORMAT_VERSION) {
            return AssetHeader(count, HEADER_BYTES.toLong(), "")
        }

        val metadataLengthBytes = readRange(HEADER_BYTES.toLong(), METADATA_LENGTH_BYTES)
        require(metadataLengthBytes.size == METADATA_LENGTH_BYTES) {
            "Truncated rail geometry metadata length."
        }
        val metadataLength = ByteBuffer.wrap(metadataLengthBytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .int
        require(metadataLength in 2..MAX_METADATA_BYTES) {
            "Invalid rail geometry metadata length: $metadataLength"
        }
        val metadataBytes = readRange(
            (HEADER_BYTES + METADATA_LENGTH_BYTES).toLong(),
            metadataLength
        )
        require(metadataBytes.size == metadataLength) { "Truncated rail geometry metadata row." }
        val metadataJson = String(metadataBytes, StandardCharsets.UTF_8)
        require(metadataJson.startsWith("{") && metadataJson.endsWith("}")) {
            "Invalid rail geometry metadata JSON."
        }
        return AssetHeader(
            tileCount = count,
            directoryOffset = HEADER_BYTES.toLong() + METADATA_LENGTH_BYTES + metadataLength,
            metadataJson = metadataJson
        )
    }

    private fun readDirectory(header: AssetHeader): Map<Int, TileEntry> {
        val directoryLength = Math.multiplyExact(header.tileCount, DIRECTORY_ENTRY_BYTES)
        val rawDirectory = readRange(header.directoryOffset, directoryLength)
        require(rawDirectory.size == directoryLength) { "Truncated rail geometry directory." }
        val buffer = ByteBuffer.wrap(rawDirectory).order(ByteOrder.LITTLE_ENDIAN)
        val result = LinkedHashMap<Int, TileEntry>(header.tileCount)
        repeat(header.tileCount) {
            val tileId = buffer.int
            val offset = buffer.long
            val segmentCount = buffer.int
            require(offset >= header.directoryOffset + directoryLength) {
                "Invalid rail geometry tile offset."
            }
            require(segmentCount in 1..MAX_SEGMENTS_PER_TILE) {
                "Invalid segment count for rail tile $tileId."
            }
            require(result.put(tileId, TileEntry(offset, segmentCount)) == null) {
                "Duplicate rail geometry tile ID: $tileId"
            }
        }
        return result
    }

    private fun readTile(entry: TileEntry): List<RailSegment> {
        val byteCount = Math.multiplyExact(entry.segmentCount, SEGMENT_BYTES)
        val bytes = readRange(entry.offset, byteCount)
        require(bytes.size == byteCount) { "Truncated rail geometry tile payload." }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(entry.segmentCount) {
            val id = buffer.long
            val startLat = buffer.int / COORDINATE_SCALE
            val startLon = buffer.int / COORDINATE_SCALE
            val endLat = buffer.int / COORDINATE_SCALE
            val endLon = buffer.int / COORDINATE_SCALE
            RailSegment(
                id = id,
                startLatitude = startLat,
                startLongitude = startLon,
                endLatitude = endLat,
                endLongitude = endLon
            )
        }
    }

    private fun isValidIndiaCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in INDIA_MIN_LATITUDE..INDIA_MAX_LATITUDE &&
            longitude in INDIA_MIN_LONGITUDE..INDIA_MAX_LONGITUDE

    private fun tileId(latitudeTile: Int, longitudeTile: Int): Int =
        latitudeTile * LONGITUDE_TILE_STRIDE + longitudeTile

    companion object {
        const val ASSET_NAME = "rail_corridor.bin"
        const val DEFAULT_CORRIDOR_METERS = 200.0

        private const val LEGACY_FORMAT_VERSION = 1
        private const val FORMAT_VERSION = 2
        private const val HEADER_BYTES = 16
        private const val METADATA_LENGTH_BYTES = 4
        private const val MAX_METADATA_BYTES = 131_072
        private const val DIRECTORY_ENTRY_BYTES = 16
        private const val SEGMENT_BYTES = 24
        private const val MAX_TILE_COUNT = 100_000
        private const val MAX_SEGMENTS_PER_TILE = 250_000
        private const val MAX_CACHED_TILES = 48
        private const val TILES_PER_DEGREE = 10.0
        private const val LONGITUDE_TILE_STRIDE = 3_600
        private const val COORDINATE_SCALE = 10_000_000.0
        private const val INDIA_MIN_LATITUDE = 6.0
        private const val INDIA_MAX_LATITUDE = 37.0
        private const val INDIA_MIN_LONGITUDE = 68.0
        private const val INDIA_MAX_LONGITUDE = 98.0
        private val MAGIC = byteArrayOf(
            'F'.code.toByte(), 'Y'.code.toByte(), 'T'.code.toByte(), 'R'.code.toByte(),
            'A'.code.toByte(), 'I'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte()
        )
    }
}
