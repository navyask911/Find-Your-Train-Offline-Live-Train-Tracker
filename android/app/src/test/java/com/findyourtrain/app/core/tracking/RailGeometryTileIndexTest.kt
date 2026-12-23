package com.findyourtrain.app.core.tracking

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RailGeometryTileIndexTest {
    @Test
    fun readsOnlyTheNearbyTilePayloadsAndReturnsItsSegments() {
        val nearTile = tileId(120, 770)
        val farTile = tileId(250, 850)
        val asset = buildAsset(
            mapOf(
                nearTile to listOf(segment(101L, 12.0, 77.0, 12.0, 77.01)),
                farTile to listOf(segment(999L, 25.0, 85.0, 25.0, 85.01))
            )
        )
        val reads = mutableListOf<Pair<Long, Int>>()
        val index = RailGeometryTileIndex { offset, length ->
            reads += offset to length
            asset.copyOfRange(offset.toInt(), offset.toInt() + length)
        }

        val matcher = index.matcherFor(12.0009, 77.005)

        assertNotNull(matcher)
        matcher!!
        assertEquals(2, index.tileCount)
        assertTrue(matcher.isInsideRailCorridor(12.0009, 77.005))
        assertTrue(reads.any { it.second == 24 })
        assertTrue(reads.none { it.second == 0 })
        // Only the requested 0.1° neighborhood was fetched; the far tile body
        // remains in the asset and was not read.
        val farPayloadOffset = tilePayloadOffset(asset, farTile)
        assertTrue(reads.none { it.first == farPayloadOffset })
    }

    @Test
    fun neighboringTileIsLoadedForFixCloseToTileBoundary() {
        val lineTile = tileId(121, 770)
        val asset = buildAsset(
            mapOf(
                lineTile to listOf(segment(7L, 12.1, 77.0, 12.1, 77.01))
            )
        )
        val index = RailGeometryTileIndex { offset, length ->
            asset.copyOfRange(offset.toInt(), offset.toInt() + length)
        }

        val matcher = index.matcherFor(12.0995, 77.005)

        assertNotNull(matcher)
        assertTrue(matcher!!.isInsideRailCorridor(12.0995, 77.005))
    }

    @Test
    fun noMatchingTilesReturnsNull() {
        val asset = buildAsset(
            mapOf(tileId(250, 850) to listOf(segment(3L, 25.0, 85.0, 25.0, 85.01)))
        )
        val index = RailGeometryTileIndex { offset, length ->
            asset.copyOfRange(offset.toInt(), offset.toInt() + length)
        }

        assertNull(index.matcherFor(12.0, 77.0))
        assertNull(index.matcherFor(40.0, 77.0))
    }

    private fun buildAsset(tiles: Map<Int, List<RailSegment>>): ByteArray {
        val sorted = tiles.toSortedMap()
        val directoryBytes = sorted.size * 16
        var offset = 16L + directoryBytes
        val payloads = mutableListOf<ByteArray>()
        val directory = ByteBuffer.allocate(directoryBytes).order(ByteOrder.LITTLE_ENDIAN)
        sorted.forEach { (tileId, segments) ->
            val payload = ByteBuffer.allocate(segments.size * 24).order(ByteOrder.LITTLE_ENDIAN)
            segments.forEach { segment ->
                payload.putLong(segment.id)
                payload.putInt((segment.startLatitude * 1e7).toInt())
                payload.putInt((segment.startLongitude * 1e7).toInt())
                payload.putInt((segment.endLatitude * 1e7).toInt())
                payload.putInt((segment.endLongitude * 1e7).toInt())
            }
            directory.putInt(tileId)
            directory.putLong(offset)
            directory.putInt(segments.size)
            payloads += payload.array()
            offset += payload.capacity()
        }

        val header = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        header.put("FYTRAIL1".toByteArray(Charsets.US_ASCII))
        header.putInt(1)
        header.putInt(sorted.size)
        return header.array() + directory.array() + payloads.fold(ByteArray(0)) { a, b -> a + b }
    }

    private fun segment(
        id: Long,
        startLat: Double,
        startLon: Double,
        endLat: Double,
        endLon: Double
    ) = RailSegment(id, startLat, startLon, endLat, endLon)

    private fun tilePayloadOffset(asset: ByteArray, tileId: Int): Long {
        val directory = ByteBuffer.wrap(asset, 16, asset.size - 16).order(ByteOrder.LITTLE_ENDIAN)
        repeat(ByteBuffer.wrap(asset).order(ByteOrder.LITTLE_ENDIAN).getInt(12)) {
            val currentId = directory.int
            val offset = directory.long
            directory.int
            if (currentId == tileId) return offset
        }
        error("Tile $tileId was not found.")
    }

    private fun tileId(latTile: Int, lonTile: Int): Int = latTile * 3600 + lonTile
}
