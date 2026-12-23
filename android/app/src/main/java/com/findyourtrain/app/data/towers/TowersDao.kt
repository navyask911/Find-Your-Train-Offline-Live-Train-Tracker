package com.findyourtrain.app.data.towers

import androidx.room.Dao
import androidx.room.Query

@Dao
interface TowersDao {

    @Query(
        """
        SELECT * FROM cell_towers
        WHERE cid = :cid AND lac = :lac AND mnc = :mnc
        LIMIT 1
        """
    )
    suspend fun lookupTower(cid: Int, lac: Int, mnc: Int): CellTowerEntity?

    @Query(
        """
        SELECT * FROM cell_towers
        WHERE route_segment_id = :routeSegmentId
        ORDER BY offset_km ASC
        """
    )
    suspend fun getTowersForSegment(routeSegmentId: Int): List<CellTowerEntity>

    @Query("SELECT COUNT(*) FROM cell_towers")
    suspend fun countTowers(): Int
}
