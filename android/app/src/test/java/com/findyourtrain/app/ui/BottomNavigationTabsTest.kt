package com.findyourtrain.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BottomNavigationTabsTest {
    @Test
    fun bottomNavigationContainsAllFourPrimaryScreensInOrder() {
        assertEquals(
            listOf("Search Trains", "Live Tracking", "PNR", "Tickets"),
            MAIN_BOTTOM_NAVIGATION_TABS.map { it.label }
        )
        assertEquals(
            listOf(BottomTab.SEARCH, BottomTab.LIVE, BottomTab.PNRS, BottomTab.UPDATES),
            MAIN_BOTTOM_NAVIGATION_TABS.map { it.tab }
        )
    }
}
