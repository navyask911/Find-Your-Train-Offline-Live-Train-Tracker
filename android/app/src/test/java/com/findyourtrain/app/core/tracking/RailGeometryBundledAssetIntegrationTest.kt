package com.findyourtrain.app.core.tracking

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class RailGeometryBundledAssetIntegrationTest {
    @Test
    fun bundledHdxAssetAcceptsKnownRailCoordinateAndRejectsOffRailCoordinate() {
        val asset = locateBundledAsset()
        assumeTrue(
            "Generated rail_corridor.bin is not in src/main/assets yet; real-asset assertions activate when it is committed.",
            asset != null && asset.isFile
        )
        val file = requireNotNull(asset)
        assertTrue("rail_corridor.bin must remain below 5 MiB", file.length() < MAX_ASSET_BYTES)

        RandomAccessFile(file, "r").use { reader ->
            val index = RailGeometryTileIndex { offset, length ->
                require(offset >= 0L && length >= 0 && offset + length <= reader.length()) {
                    "Requested tile range is outside the bundled rail asset."
                }
                val bytes = ByteArray(length)
                reader.seek(offset)
                reader.readFully(bytes)
                bytes
            }

            val metadata = index.metadataJson
            assertTrue(metadata.contains("\\"schema_version\\":2"))
            assertTrue(metadata.contains("\\"generated_at\\":"))
            assertTrue(metadata.contains("\\"source\\":"))
            assertTrue(metadata.contains("\\"license\\":\\"ODbL\\""))
            assertTrue(metadata.contains("\\"attribution\\":"))

            // OpenStreetMap node 2669084978 is KSR Bengaluru City railway station
            // (railway=station, public_transport=station), not the nearby Majestic metro.
            val ksrLatitude = 12.97817
            val ksrLongitude = 77.56956
            val bengaluruMatcher = index.matcherFor(ksrLatitude, ksrLongitude)
            assertNotNull(
                "KSR Bengaluru City railway-station coordinate should load a nearby geometry tile.",
                bengaluruMatcher
            )

            val matcher = requireNotNull(bengaluruMatcher)
            val nearestRail = matcher.snapToNearestSegment(ksrLatitude, ksrLongitude)
            assertTrue(
                "KSR Bengaluru City railway-station coordinate must be inside the 200 m corridor; " +
                    "nearest distance=${nearestRail?.distanceMeters} m, " +
                    "segmentId=${nearestRail?.segmentId}, " +
                    "snapped=(${nearestRail?.latitude}, ${nearestRail?.longitude}).",
                matcher.isInsideRailCorridor(ksrLatitude, ksrLongitude)
            )

            // Arabian Sea west of Mumbai: this is deliberately far from land rail corridors.
            val seaMatcher = index.matcherFor(18.90, 72.00)
            assertFalse(
                "A coordinate well offshore must not pass the railway corridor gate.",
                seaMatcher?.isInsideRailCorridor(18.90, 72.00) ?: false
            )
        }
    }

    private fun locateBundledAsset(): File? {
        var directory: File? = File(System.getProperty("user.dir")).canonicalFile
        repeat(10) {
            val current = directory ?: return null
            val candidates = listOf(
                File(current, "src/main/assets/rail_corridor.bin"),
                File(current, "android/app/src/main/assets/rail_corridor.bin")
            )
            candidates.firstOrNull { it.isFile }?.let { return it }
            directory = current.parentFile
        }
        return null
    }

    private companion object {
        const val MAX_ASSET_BYTES = 5L * 1024L * 1024L
    }
}
