package com.findyourtrain.app.core.tracking

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor

/**
 * Random-access reader for the compact HOT/OSM rail_corridor.bin asset.
 *
 * The asset starts with a 16-byte header (magic, format version, tile count),
 * followed by 16-byte directory entries (tile ID, absolute byte offset,
 * segment count). Tile payloads contain fixed 24-byte segment records:
 * Long ID and four signed Int coordinates scaled by 1e7 degrees.
 *
 * This class is platform-free. Android supplies the range reader through an
 * uncompressed AssetFileDescriptor; JVM tests use an in-memory byte array.
 */
class RailGeometryTileIndex(
    private val readRange: (offset: Long, length: Int) -> ByteArray
) {
    private data class TileEntry(
        val offset: Long,
        val segmentCount: Int
    )

    private val directory: Map<Int, TileEntry> = readDirectory()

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

    private fun readDirectory(): Map<Int, TileEntry> {
        val header = readRange(0L, HEADER_BYTES)
        require(header.size == HEADER_BYTES) { "Truncated rail geometry header." }
        val headerBuffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(MAGIC.size)
        headerBuffer.get(magic)
        require(magic.contentEquals(MAGIC)) { "Unrecognized rail geometry asset." }

        val version = headerBuffer.int
        require(version == FORMAT_VERSION) { "Unsupported rail geometry version: $version" }
        val count = headerBuffer.int
        require(count in 0..MAX_TILE_COUNT) { "Invalid rail geometry tile count: $count" }

        val directoryLength = Math.multiplyExact(count, DIRECTORY_ENTRY_BYTES)
        val rawDirectory = readRange(HEADER_BYTES.toLong(), directoryLength)
        require(rawDirectory.size == directoryLength) { "Truncated rail geometry directory." }
        val buffer = ByteBuffer.wrap(rawDirectory).order(ByteOrder.LITTLE_ENDIAN)
        val result = LinkedHashMap<Int, TileEntry>(count)
        repeat(count) {
            val tileId = buffer.int
            val offset = buffer.long
            val segmentCount = buffer.int
            require(offset >= HEADER_BYTES + directoryLength) { "Invalid rail geometry tile offset." }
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

        private const val FORMAT_VERSION = 1
        private const val HEADER_BYTES = 16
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
