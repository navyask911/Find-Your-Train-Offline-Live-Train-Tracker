package com.findyourtrain.app.core.util

/**
 * Crowdsourced platform trust & anti-spam consensus helper.
 * - Green badge (`PF X ✓`): Verified by riders within the last 7 days.
 * - Grey badge (`PF X ~`): OSM or historical estimated average.
 * - Requires 3 matching reports before promoting a platform change.
 */
object PlatformConsensus {
    const val VERIFIED_FRESHNESS_MS = 7L * 86_400_000L
    const val CONSENSUS_THRESHOLD = 3

    data class TrustBadge(
        val platformNo: String,
        val isVerifiedRecent: Boolean,
        val label: String
    )

    fun evaluateBadge(
        platformNo: String?,
        fallbackHint: String?,
        source: String?,
        confidenceCount: Int?,
        lastVerifiedAt: Long?,
        nowMs: Long = System.currentTimeMillis()
    ): TrustBadge {
        val number = sequenceOf(platformNo, fallbackHint)
            .mapNotNull { value ->
                value?.trim()?.takeIf {
                    it.isNotEmpty() && it != "—" && it != "–" && it != "-" &&
                        !it.equals("n/a", ignoreCase = true)
                }
            }
            .firstOrNull()
        if (number == null) return TrustBadge("", false, "")
        val recent = lastVerifiedAt != null && (nowMs - lastVerifiedAt) <= VERIFIED_FRESHNESS_MS
        val isVerified = source == "USER_CONFIRMED" && recent
        val label = if (isVerified) {
            "PF $number ✓ · ${confidenceCount ?: 1} riders"
        } else {
            val tag = if (source == "OSM") "OSM" else "Est."
            "PF $number ~ · $tag"
        }
        return TrustBadge(number, isVerified, label)
    }

    data class ConsensusResult(
        val platformNo: String,
        val source: String,
        val confidenceCount: Int,
        val lastVerifiedAt: Long,
        val promoted: Boolean
    )

    /**
     * Applies a 1-tap platform confirmation using the 3-report consensus rule:
     * - Confirming the currently displayed platform increments confidence immediately.
     * - Switching to a DIFFERENT platform requires 3 matching pending reports.
     */
    fun applyReport(
        currentPlatformNo: String?,
        currentSource: String?,
        currentConfidenceCount: Int,
        chosenPlatform: String,
        pendingMatchCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ): ConsensusResult {
        val normalizedChosen = chosenPlatform.trim().uppercase()
        if (currentPlatformNo != null && currentPlatformNo.equals(normalizedChosen, ignoreCase = true)) {
            return ConsensusResult(
                platformNo = normalizedChosen,
                source = "USER_CONFIRMED",
                confidenceCount = currentConfidenceCount + 1,
                lastVerifiedAt = nowMs,
                promoted = true
            )
        }

        val nextCount = pendingMatchCount + 1
        return if (nextCount >= CONSENSUS_THRESHOLD) {
            ConsensusResult(
                platformNo = normalizedChosen,
                source = "USER_CONFIRMED",
                confidenceCount = nextCount,
                lastVerifiedAt = nowMs,
                promoted = true
            )
        } else {
            ConsensusResult(
                platformNo = currentPlatformNo ?: normalizedChosen,
                source = currentSource ?: "ESTIMATED",
                confidenceCount = currentConfidenceCount.coerceAtLeast(1),
                lastVerifiedAt = nowMs,
                promoted = false
            )
        }
    }

    fun formatMinutes(minutesSinceMidnight: Int): String {
        val dayOffset = minutesSinceMidnight / 1440
        val minsInDay = ((minutesSinceMidnight % 1440) + 1440) % 1440
        val hh = (minsInDay / 60).toString().padStart(2, '0')
        val mm = (minsInDay % 60).toString().padStart(2, '0')
        return if (dayOffset > 0) "$hh:$mm +${dayOffset}d" else "$hh:$mm"
    }

    fun decodeRunDays(bitmask: Int): String = when (bitmask) {
        127 -> "Daily"
        63 -> "Mon–Sat"
        125 -> "Except Tue"
        else -> {
            val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            names.filterIndexed { i, _ -> (bitmask and (1 shl i)) != 0 }.joinToString(", ")
        }
    }
}
