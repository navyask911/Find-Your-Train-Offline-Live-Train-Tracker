package com.findyourtrain.app.data.towers.cache

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface VerifiedTowerCacheDao {
    @Query(
        """
        SELECT * FROM verified_tower_cache
        WHERE cid = :cid AND lac = :lac AND mnc = :mnc
        LIMIT 1
        """
    )
    suspend fun lookup(cid: Long, lac: Int, mnc: Int): VerifiedTowerCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<VerifiedTowerCacheEntity>)

    @Query("DELETE FROM verified_tower_cache")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceSnapshot(records: List<VerifiedTowerCacheEntity>) {
        clearAll()
        insertAll(records)
    }

    @Query("SELECT COUNT(*) FROM verified_tower_cache")
    suspend fun count(): Int
}
