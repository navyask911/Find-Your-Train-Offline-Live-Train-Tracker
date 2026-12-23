package com.findyourtrain.app.data.towers.cache

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "verified_tower_cache",
    primaryKeys = ["cid", "lac", "mnc"],
    indices = [Index(value = ["last_seen_epoch"], name = "idx_verified_tower_seen")]
)
data class VerifiedTowerCacheEntity(
    @ColumnInfo(name = "cid") val cid: Long,
    @ColumnInfo(name = "lac") val lac: Int,
    @ColumnInfo(name = "mnc") val mnc: Int,
    @ColumnInfo(name = "lat") val latitude: Double,
    @ColumnInfo(name = "lon") val longitude: Double,
    @ColumnInfo(name = "sample_count") val sampleCount: Int,
    @ColumnInfo(name = "last_seen_epoch") val lastSeenEpoch: Long
)
