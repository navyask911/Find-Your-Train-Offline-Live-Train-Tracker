package com.findyourtrain.app.data.timetable

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetablePatchOverlayTest {

    @Test
    fun absentOverlayFallsBackToBundledTimetable() {
        val missing = File.createTempFile("missing-timetable-patch", ".json")
        assertTrue(missing.delete())
        val bundled = listOf(bundledStop())

        val overlay = TimetablePatchOverlay.load(missing)

        assertTrue(overlay.isEmpty)
        assertEquals(bundled, overlay.applyTo(12627, bundled))
    }

    @Test
    fun matchingPatchOverridesTimingAndPlatformHint() {
        val overlay = loadOverlay(
            """
            {
              "schema_version": 1,
              "patch_version": "2026.12.1",
              "source": "datameet",
              "patches": [{
                "train_no": 12627,
                "stop_seq": 2,
                "station_code": "SBC",
                "arrival_min": 550,
                "departure_min": 555,
                "platform_hint": "2A"
              }]
            }
            """.trimIndent()
        )

        val patched = overlay.applyTo(12627, listOf(bundledStop())).single()

        assertEquals(550, patched.arrivalMin)
        assertEquals(555, patched.departureMin)
        assertEquals("2A", patched.platformHint)
    }

    @Test
    fun nonMatchingTrainOrStopPreservesBundledValues() {
        val overlay = loadOverlay(
            """
            {
              "schema_version": 1,
              "patch_version": "2026.12.1",
              "source": "osm-hdx",
              "patches": [{
                "train_no": 12627,
                "stop_seq": 3,
                "station_code": "SBC",
                "arrival_min": 550,
                "platform_hint": "2A"
              }]
            }
            """.trimIndent()
        )
        val bundled = listOf(bundledStop())

        assertEquals(bundled, overlay.applyTo(12627, bundled))
        assertEquals(bundled, overlay.applyTo(12628, bundled))
    }

    @Test
    fun corruptOrInvalidPayloadIsIgnoredWithoutCrashing() {
        val invalidPayloads = listOf(
            "{not-json",
            """{"schema_version":99,"patch_version":"1.0","source":"datameet","patches":[]}""",
            """
            {
              "schema_version": 1,
              "patch_version": "1.0",
              "source": "datameet",
              "patches": [
                {"train_no":12627,"stop_seq":2,"station_code":"SBC","arrival_min":500},
                {"train_no":12627,"stop_seq":2,"station_code":"SBC","departure_min":510}
              ]
            }
            """.trimIndent()
        )
        val bundled = listOf(bundledStop())

        invalidPayloads.forEach { payload ->
            val overlay = loadOverlay(payload)
            assertTrue(overlay.isEmpty)
            assertEquals(bundled, overlay.applyTo(12627, bundled))
        }
    }

    @Test
    fun partialPatchRetainsOtherBundledValuesWithoutMutatingInput() {
        val overlay = loadOverlay(
            """
            {
              "schema_version": 1,
              "patch_version": "1.0.1",
              "source": "indian-railways-open-data",
              "patches": [{
                "train_no": 12627,
                "stop_seq": 2,
                "station_code": "SBC",
                "departure_min": 555
              }]
            }
            """.trimIndent()
        )
        val bundled = listOf(bundledStop())
        val patched = overlay.applyTo(12627, bundled).single()

        assertEquals(540, patched.arrivalMin)
        assertEquals(555, patched.departureMin)
        assertEquals("1", patched.platformHint)
        assertEquals(540, bundled.single().arrivalMin)
    }

    private fun loadOverlay(payload: String): TimetablePatchOverlay {
        val file = File.createTempFile("timetable-patch", ".json")
        try {
            file.writeText(payload, Charsets.UTF_8)
            return TimetablePatchOverlay.load(file)
        } finally {
            file.delete()
        }
    }

    private fun bundledStop() = StopWithStationRow(
        stopSeq = 2,
        stationCode = "SBC",
        stationName = "KSR Bengaluru",
        arrivalMin = 540,
        departureMin = 545,
        distanceKm = 12.5,
        platformHint = "1",
        stationLat = 12.97,
        stationLon = 77.59,
        platformNo = null,
        platformSource = null,
        confidenceCount = null,
        lastVerifiedAt = null
    )
}
