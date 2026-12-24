package com.findyourtrain.app.core.util

import java.util.Locale

/**
 * Deterministic retention decisions for data that remains on this device.
 *
 * Every time-based decision requires a caller-supplied epoch-millisecond clock.
 * This object does not read a clock, access storage, or perform deletion itself.
 */
object LocalRetentionPolicy {
    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1_000L

    const val DEFAULT_PNR_GRACE_WINDOW_MS = 30L * MILLIS_PER_DAY
    const val MAX_RECENT_SEARCHES = 25
    const val LEARNED_TOWER_STALE_AFTER_MS = 180L * MILLIS_PER_DAY

    /**
     * True only when a valid journey timestamp is strictly older than the
     * configured grace period before now. The exact cutoff is still retained.
     */
    fun isSavedPnrEligibleForCleanup(
        journeyAtMs: Long?,
        nowMs: Long,
        graceWindowMs: Long = DEFAULT_PNR_GRACE_WINDOW_MS
    ): Boolean {
        val journey = journeyAtMs?.takeIf(::isValidTimestamp) ?: return false
        if (!isValidTimestamp(nowMs) || graceWindowMs < 0L) return false
        val cutoff = subtractWithoutOverflow(nowMs, graceWindowMs)
        return journey < cutoff
    }

    /**
     * Returns the newest recent searches first, deduplicated by the
     * case-insensitive (query type, query value) pair and capped at 25 items.
     *
     * Entries with blank keys or invalid timestamps are retained rather than
     * treated as deletion candidates. Invalid timestamps sort after valid ones;
     * equal timestamps retain their original input order.
     */
    fun <T> enforceRecentSearchCap(
        items: List<T>,
        queryType: (T) -> String?,
        queryValue: (T) -> String?,
        searchedAtMs: (T) -> Long?,
        maxItems: Int = MAX_RECENT_SEARCHES
    ): List<T> {
        val cap = if (maxItems < 0) MAX_RECENT_SEARCHES else maxItems.coerceAtMost(MAX_RECENT_SEARCHES)
        if (cap == 0 || items.isEmpty()) return emptyList()

        val ordered = items.withIndex().sortedWith(
            compareByDescending<IndexedValue<T>> { indexed ->
                searchedAtMs(indexed.value)
                    ?.takeIf(::isValidTimestamp)
                    ?: Long.MIN_VALUE
            }.thenBy { it.index }
        )

        val seenKeys = HashSet<SearchKey>()
        val retained = ArrayList<T>(minOf(cap, items.size))
        for (indexed in ordered) {
            val item = indexed.value
            val type = queryType(item)?.trim()
            val value = queryValue(item)?.trim()
            val key = if (type.isNullOrEmpty() || value.isNullOrEmpty()) {
                null
            } else {
                SearchKey(type.lowercase(Locale.ROOT), value.lowercase(Locale.ROOT))
            }

            if (key == null || seenKeys.add(key)) {
                retained += item
                if (retained.size == cap) break
            }
        }
        return retained
    }

    /**
     * True only for a single-sighting learned tower whose valid last-seen time
     * is strictly older than the staleness boundary. Repeat sightings are kept.
     */
    fun isLearnedTowerEligibleForCleanup(
        lastSeenAtMs: Long?,
        seenCount: Int,
        nowMs: Long,
        staleAfterMs: Long = LEARNED_TOWER_STALE_AFTER_MS
    ): Boolean {
        if (seenCount != 1 || !isValidTimestamp(nowMs) || staleAfterMs < 0L) return false
        val lastSeen = lastSeenAtMs?.takeIf(::isValidTimestamp) ?: return false
        val cutoff = subtractWithoutOverflow(nowMs, staleAfterMs)
        return lastSeen < cutoff
    }

    private fun isValidTimestamp(value: Long): Boolean = value > 0L

    private fun subtractWithoutOverflow(value: Long, amount: Long): Long =
        if (amount > 0L && value < Long.MIN_VALUE + amount) {
            Long.MIN_VALUE
        } else {
            value - amount
        }

    private data class SearchKey(
        val queryType: String,
        val queryValue: String
    )
}
