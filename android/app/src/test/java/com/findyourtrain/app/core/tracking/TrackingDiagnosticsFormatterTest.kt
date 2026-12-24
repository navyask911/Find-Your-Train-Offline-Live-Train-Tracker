package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingDiagnosticsFormatterTest {

    @Test
    fun formatsFullActiveSnapshotWithAllFields() {
        val summary = TrackingDiagnosticsFormatter.format(
            TrackingDiagnosticsSnapshot(
                activeMatchSource = TrackingMatchSource.LOCAL_LEARNED,
                insideTrainGpsGateEnabled = true,
                smoothedHandoffSpeedKmh = 48.25,
                lastCorridorCheck = TrackingCorridorStatus.INSIDE_CORRIDOR,
                learnedTowerCount = 17
            )
        )

        assertEquals(
            listOf(
                "Tracking Diagnostics",
                "Active match source: LOCAL_LEARNED",
                "Inside Train? GPS gate: ON",
                "Smoothed handoff speed: 48.3 km/h",
                "Last corridor check: INSIDE_CORRIDOR",
                "Learned towers (local): 17"
            ).joinToString("\n"),
            summary
        )
    }

    @Test
    fun missingOrInvalidSpeedUsesPlaceholderAndNoneSourceFallback() {
        val missing = TrackingDiagnosticsFormatter.format(
            TrackingDiagnosticsSnapshot(
                activeMatchSource = TrackingMatchSource.NONE,
                smoothedHandoffSpeedKmh = null
            )
        )
        assertTrue(missing.contains("Active match source: NONE"))
        assertTrue(missing.contains("Smoothed handoff speed: --"))
        assertTrue(missing.contains("Inside Train? GPS gate: OFF"))
        assertTrue(missing.contains("Last corridor check: UNCHECKED"))

        val invalid = TrackingDiagnosticsFormatter.format(
            TrackingDiagnosticsSnapshot(smoothedHandoffSpeedKmh = Double.NaN)
        )
        assertTrue(invalid.contains("Smoothed handoff speed: --"))

        val negative = TrackingDiagnosticsFormatter.format(
            TrackingDiagnosticsSnapshot(smoothedHandoffSpeedKmh = -1.0)
        )
        assertTrue(negative.contains("Smoothed handoff speed: --"))
    }

    @Test
    fun summaryNeverIncludesPnrHashesOrRawIdentifierLabels() {
        val summary = TrackingDiagnosticsFormatter.format(
            TrackingDiagnosticsSnapshot(
                activeMatchSource = TrackingMatchSource.TOWERS_DB,
                insideTrainGpsGateEnabled = true,
                smoothedHandoffSpeedKmh = 62.0,
                lastCorridorCheck = TrackingCorridorStatus.OUTSIDE_CORRIDOR,
                learnedTowerCount = 0
            )
        ).uppercase()

        listOf(
            "PNR",
            "IMEI",
            "IMSI",
            "REPORTER_HASH",
            "CELL_ID",
            "LAC",
            "MCC",
            "MNC",
            "RAW CELL",
            "TRAIN NUMBER"
        ).forEach { forbidden ->
            assertFalse("Diagnostics must not contain " + forbidden + ".", summary.contains(forbidden))
        }
        assertTrue(summary.contains("ACTIVE MATCH SOURCE: TOWERS_DB"))
    }
}
