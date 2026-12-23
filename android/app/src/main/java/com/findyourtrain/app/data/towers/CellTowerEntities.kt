package com.findyourtrain.app.data.towers

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "cell_towers",
    primaryKeys = ["cid", "lac", "mnc"],
    indices = [Index(value = ["route_segment_id"], name = "idx_segment")]
)
data class CellTowerEntity(
    @ColumnInfo(name = "cid") val cid: Int,
    @ColumnInfo(name = "lac") val lac: Int,
    @ColumnInfo(name = "mnc") val mnc: Int,
    @ColumnInfo(name = "route_segment_id") val routeSegmentId: Int,
    @ColumnInfo(name = "offset_km") val offsetKm: Double
)
