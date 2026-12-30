package com.findyourtrain.app.core.enrichment

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnknownTrainEnrichmentPolicyTest {
    @Test
    fun enrichmentRequiresHttpsEndpointApiTokenAndExplicitOptIn() {
        assertFalse(UnknownTrainEnrichmentPolicy.isEnabled("", "", "", false))
        assertFalse(
            UnknownTrainEnrichmentPolicy.isEnabled(
                "https://example.org/enrich", "public-token", "base64-public-key", false
            )
        )
        assertFalse(
            UnknownTrainEnrichmentPolicy.isEnabled(
                "https://example.org/enrich", "", "base64-public-key", true
            )
        )
        assertFalse(
            UnknownTrainEnrichmentPolicy.isEnabled(
                "https://example.org/enrich", "public-token", "", true
            )
        )
        assertFalse(
            UnknownTrainEnrichmentPolicy.isEnabled(
                "http://example.org/enrich", "public-token", "base64-public-key", true
            )
        )
        assertTrue(
            UnknownTrainEnrichmentPolicy.isEnabled(
                "https://example.org/enrich", "public-token", "base64-public-key", true
            )
        )
    }
}
