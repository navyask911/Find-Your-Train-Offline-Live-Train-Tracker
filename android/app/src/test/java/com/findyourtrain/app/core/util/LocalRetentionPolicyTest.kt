package com.findyourtrain.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRetentionPolicyTest {

    @Test
    fun savedPnrIsRetainedWithinGraceAndFlaggedOnlyAfterThirtyDaysPastDeparture() {
        val now = 2_000_000_000_000L
        val cutoff = now - LocalRetentionPolicy.DEFAULT_PNR_GRACE_WINDOW_MS

        assertFalse(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = cutoff + 1L,
                nowMs = now
            )
        )
        assertFalse(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = cutoff,
                nowMs = now
            )
        )
        assertTrue(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = cutoff - 1L,
                nowMs = now
            )
        )
        assertFalse(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = now + 1L,
                nowMs = now
            )
        )
        val customGrace = 10L * 24L * 60L * 60L * 1_000L
        assertFalse(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = now - customGrace,
                nowMs = now,
                graceWindowMs = customGrace
            )
        )
        assertTrue(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = now - customGrace - 1L,
                nowMs = now,
                graceWindowMs = customGrace
            )
        )
        assertFalse(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = 1L,
                nowMs = now,
                graceWindowMs = -1L
            )
        )
    }

    @Test
    fun recentSearchesAreNewestFirstCaseInsensitiveDeduplicatedAndCappedAtTwentyFive() {
        val entries = buildList {
            for (index in 29 downTo 0) {
                add(
                    SearchEntry(
                        queryType = "TRAIN",
                        queryValue = "Q$index",
                        searchedAtMs = 10_000L + index
                    )
                )
            }
            add(
                SearchEntry(
                    queryType = "train",
                    queryValue = "q29",
                    searchedAtMs = 1L
                )
            )
            add(
                SearchEntry(
                    queryType = "ROUTE",
                    queryValue = "Q29",
                    searchedAtMs = 20_000L
                )
            )
        }

        val retained = LocalRetentionPolicy.enforceRecentSearchCap(
            items = entries,
            queryType = SearchEntry::queryType,
            queryValue = SearchEntry::queryValue,
            searchedAtMs = SearchEntry::searchedAtMs,
            maxItems = 30
        )

        assertEquals(25, retained.size)
        assertEquals("Q29", retained.first().queryValue)
        assertEquals("Q6", retained.last().queryValue)
        assertEquals(
            1,
            retained.count {
                it.queryType.equals("TRAIN", ignoreCase = true) &&
                    it.queryValue.equals("Q29", ignoreCase = true)
            }
        )
        assertEquals("ROUTE", retained.first().queryType)
    }

    @Test
    fun learnedTowerStalenessRequiresOlderThanBoundaryAndExactlyOneSighting() {
        val now = 2_000_000_000_000L
        val cutoff = now - LocalRetentionPolicy.LEARNED_TOWER_STALE_AFTER_MS

        assertFalse(
            LocalRetentionPolicy.isLearnedTowerEligibleForCleanup(
                lastSeenAtMs = cutoff,
                seenCount = 1,
                nowMs = now
            )
        )
        assertTrue(
            LocalRetentionPolicy.isLearnedTowerEligibleForCleanup(
                lastSeenAtMs = cutoff - 1L,
                seenCount = 1,
                nowMs = now
            )
        )
        assertFalse(
            LocalRetentionPolicy.isLearnedTowerEligibleForCleanup(
                lastSeenAtMs = cutoff - 1L,
                seenCount = 2,
                nowMs = now
            )
        )
        assertFalse(
            LocalRetentionPolicy.isLearnedTowerEligibleForCleanup(
                lastSeenAtMs = cutoff - 1L,
                seenCount = 0,
                nowMs = now
            )
        )
    }

    @Test
    fun nullEmptyAndInvalidTimestampsAreNeverMarkedForCleanup() {
        val now = 2_000_000_000_000L

        listOf(null, 0L, -1L).forEach { timestamp ->
            assertFalse(
                LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                    journeyAtMs = timestamp,
                    nowMs = now
                )
            )
            assertFalse(
                LocalRetentionPolicy.isLearnedTowerEligibleForCleanup(
                    lastSeenAtMs = timestamp,
                    seenCount = 1,
                    nowMs = now
                )
            )
        }

        assertFalse(
            LocalRetentionPolicy.isSavedPnrEligibleForCleanup(
                journeyAtMs = now - 90L * 24L * 60L * 60L * 1_000L,
                nowMs = 0L
            )
        )
        assertFalse(
            LocalRetentionPolicy.isLearnedTowerEligibleForCleanup(
                lastSeenAtMs = 1L,
                seenCount = 1,
                nowMs = -1L
            )
        )
    }

    @Test
    fun recentSearchesPreserveBlankKeysAndInvalidTimestampRowsWithoutCrashing() {
        val invalidTimestamp = SearchEntry("TRAIN", "invalid-time", null)
        val blankValue = SearchEntry("TRAIN", "  ", 50L)
        val emptyType = SearchEntry("", "route-value", 40L)
        val valid = SearchEntry("TRAIN", "valid", 60L)

        val retained = LocalRetentionPolicy.enforceRecentSearchCap(
            items = listOf(invalidTimestamp, blankValue, emptyType, valid),
            queryType = SearchEntry::queryType,
            queryValue = SearchEntry::queryValue,
            searchedAtMs = SearchEntry::searchedAtMs
        )

        assertEquals(listOf("valid", "  ", "route-value", "invalid-time"), retained.map { it.queryValue })
    }

    private data class SearchEntry(
        val queryType: String?,
        val queryValue: String?,
        val searchedAtMs: Long?
    )
}
