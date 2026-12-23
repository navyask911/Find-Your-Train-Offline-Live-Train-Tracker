package com.findyourtrain.app.core.util

import java.util.Locale

/**
 * Pure-Kotlin policy for detecting and deduplicating crowd-confirmed platform
 * changes. The caller persists [snapshotAlertedKeys] locally; no server-side
 * notification state or reporter identity is involved.
 */
class PlatformChangeAlertPolicy(
    previouslyAlertedKeys: Set<String> = emptySet()
) {
    private val alertedKeys = LinkedHashSet(previouslyAlertedKeys)

    @Synchronized
    fun evaluate(
        trainNo: Int,
        stationCode: String?,
        expectedPlatform: String?,
        consensusPlatform: String?
    ): PlatformChangeAlert? {
        if (trainNo !in 1..99_999) return null

        val normalizedStation = normalizeStationCode(stationCode) ?: return null
        val expected = normalizePlatform(expectedPlatform) ?: return null
        val consensus = normalizePlatform(consensusPlatform) ?: return null
        if (expected == consensus) return null

        // A key represents the new platform for this train and station, rather
        // than the old/new pair, so the same change cannot alert repeatedly.
        val dedupeKey = "$trainNo:$normalizedStation:$consensus"
        if (!alertedKeys.add(dedupeKey)) return null

        while (alertedKeys.size > MAX_REMEMBERED_CHANGES) {
            val oldest = alertedKeys.iterator().next()
            alertedKeys.remove(oldest)
        }

        return PlatformChangeAlert(
            trainNo = trainNo,
            stationCode = normalizedStation,
            previousPlatform = expected,
            newPlatform = consensus,
            dedupeKey = dedupeKey
        )
    }

    @Synchronized
    fun snapshotAlertedKeys(): Set<String> = alertedKeys.toSet()

    private fun normalizeStationCode(value: String?): String? {
        val normalized = value?.trim()?.uppercase(Locale.ROOT) ?: return null
        return normalized.takeIf(STATION_CODE_PATTERN::matches)
    }

    private fun normalizePlatform(value: String?): String? {
        val normalized = value?.trim()?.uppercase(Locale.ROOT) ?: return null
        return normalized.takeIf(PLATFORM_NUMBER_PATTERN::matches)
    }

    companion object {
        private const val MAX_REMEMBERED_CHANGES = 512
        private val STATION_CODE_PATTERN = Regex("^[A-Z0-9]{2,6}$")
        private val PLATFORM_NUMBER_PATTERN = Regex("^[A-Z0-9-]{1,6}$")
    }
}

/** Validated local-notification payload; contains no user or reporter identity. */
data class PlatformChangeAlert(
    val trainNo: Int,
    val stationCode: String,
    val previousPlatform: String,
    val newPlatform: String,
    val dedupeKey: String
)
