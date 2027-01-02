package com.findyourtrain.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PlatformConsensusTest {
    @Test
    fun missingOrPlaceholderPlatformProducesNoPfOrEstimateText() {
        val missing = PlatformConsensus.evaluateBadge(
            platformNo = null,
            fallbackHint = " — ",
            source = null,
            confidenceCount = null,
            lastVerifiedAt = null
        )
        assertEquals("", missing.platformNo)
        assertEquals("", missing.label)
    }

    @Test
    fun knownPlatformRetainsItsEstimatedTrustLabel() {
        val known = PlatformConsensus.evaluateBadge(
            platformNo = "3",
            fallbackHint = null,
            source = "OSM",
            confidenceCount = 0,
            lastVerifiedAt = null
        )
        assertEquals("3", known.platformNo)
        assertEquals("PF 3 ~ · OSM", known.label)
    }
}
