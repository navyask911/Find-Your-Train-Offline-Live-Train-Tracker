package com.findyourtrain.app.core.enrichment

object UnknownTrainEnrichmentPolicy {
    fun isEnabled(
        endpoint: String,
        apiKey: String,
        pinnedRsaPublicKey: String,
        optedIn: Boolean
    ): Boolean {
        val normalized = endpoint.trim()
        return optedIn &&
            normalized.startsWith("https://", ignoreCase = true) &&
            normalized.length <= 2_048 &&
            apiKey.isNotBlank() &&
            pinnedRsaPublicKey.isNotBlank()
    }
}
