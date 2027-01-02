package com.findyourtrain.app.data.transit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTransitDatabaseSnapshotTest {
    @Test
    fun missingMetroOrBusAssetProducesEmptyStateWithoutThrowing() {
        val snapshot = OfflineTransitDatabaseSnapshot(
            state = OfflineTransitDatabaseSnapshot.classify(
                assetAvailable = false,
                userTables = emptySet(),
                routeTable = null,
                routeRowCount = 0
            )
        )
        assertEquals(OfflineTransitDatabaseState.MISSING_ASSET, snapshot.state)
        assertTrue(snapshot.routes.isEmpty())
        assertFalse(snapshot.hasRoutes)
    }

    @Test
    fun schemaOnlyDatabaseProducesEmptyStateWithoutThrowing() {
        val state = OfflineTransitDatabaseSnapshot.classify(
            assetAvailable = true,
            userTables = setOf("bus_meta", "bus_routes", "bus_stops"),
            routeTable = null,
            routeRowCount = 0
        )
        assertEquals(OfflineTransitDatabaseState.SCHEMA_ONLY, state)
    }

    @Test
    fun routeTableWithNoRowsProducesFriendlyEmptyState() {
        val state = OfflineTransitDatabaseSnapshot.classify(
            assetAvailable = true,
            userTables = setOf("bus_routes", "bus_stops"),
            routeTable = "bus_routes",
            routeRowCount = 0
        )
        assertEquals(OfflineTransitDatabaseState.EMPTY, state)
    }

    @Test
    fun populatedRouteTableIsReadyForReadOnlyPresentation() {
        val state = OfflineTransitDatabaseSnapshot.classify(
            assetAvailable = true,
            userTables = setOf("metro_routes", "metro_stations"),
            routeTable = "metro_routes",
            routeRowCount = 2
        )
        assertEquals(OfflineTransitDatabaseState.READY, state)
    }
}
