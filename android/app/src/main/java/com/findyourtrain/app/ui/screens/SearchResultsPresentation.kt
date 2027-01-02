package com.findyourtrain.app.ui.screens

/**
 * Items before the first route row: service chips, intro, search form, optional NTES
 * fallback, optional recent-search heading + chips, result heading, and route summary.
 */
internal fun firstRouteResultLazyListIndex(
    hasNtesFallbackCard: Boolean,
    hasRecentSearches: Boolean
): Int = 3 +
    (if (hasNtesFallbackCard) 1 else 0) +
    (if (hasRecentSearches) 2 else 0) +
    2

internal fun <T, K> distinctRouteRowsByKey(
    rows: List<T>,
    keySelector: (T) -> K
): List<T> = rows.distinctBy(keySelector)
