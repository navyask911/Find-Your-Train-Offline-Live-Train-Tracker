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

            // KSR Bengaluru City railway station, Karnataka, on the Indian Railways network.
            val bengaluruMatcher = index.matcherFor(12.9767, 77.5713)
            assertNotNull("Known Indian railway coordinate should load a nearby geometry tile.", bengaluruMatcher)
            assertTrue(
                "Known Indian railway coordinate must be inside the 200 m corridor.",
                bengaluruMatcher!!.isInsideRailCorridor(12.9767, 77.5713)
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
