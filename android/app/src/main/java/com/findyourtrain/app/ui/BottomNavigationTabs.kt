package com.findyourtrain.app.ui

internal enum class BottomTab {
    SEARCH,
    LIVE,
    PNRS,
    UPDATES
}

internal data class BottomNavigationTab(
    val tab: BottomTab,
    val label: String
)

internal val MAIN_BOTTOM_NAVIGATION_TABS = listOf(
    BottomNavigationTab(BottomTab.SEARCH, "Search Trains"),
    BottomNavigationTab(BottomTab.LIVE, "Live Tracking"),
    BottomNavigationTab(BottomTab.PNRS, "PNR"),
    BottomNavigationTab(BottomTab.UPDATES, "Tickets")
)
