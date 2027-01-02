package com.findyourtrain.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchResultsPresentationTest {
    @Test
    fun findTrainsScrollTargetAccountsForCombinedRecentRowAndPointsAtFirstResult() {
        assertEquals(5, firstRouteResultLazyListIndex(false, false))
        assertEquals(6, firstRouteResultLazyListIndex(true, false))
        assertEquals(6, firstRouteResultLazyListIndex(false, true))
        assertEquals(7, firstRouteResultLazyListIndex(true, true))
    }

    @Test
    fun duplicateTrainRowsAreRemovedBeforeLazyColumnKeying() {
        val rows = listOf("12627-from", "12627-duplicate", "12628-from")
        assertEquals(
            listOf("12627-from", "12628-from"),
            distinctRouteRowsByKey(rows) { it.substringBefore('-') }
        )
    }
}
