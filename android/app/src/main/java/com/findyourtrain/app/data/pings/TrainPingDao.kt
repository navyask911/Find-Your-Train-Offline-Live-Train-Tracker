package com.findyourtrain.app.data.pings

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface TrainPingDao {
    @Query("SELECT * FROM train_ping_observation_state WHERE train_no = :trainNo LIMIT 1")
    suspend fun getObservationState(trainNo: String): TrainPingObservationStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveObservationState(state: TrainPingObservationStateEntity)

    @Insert
    suspend fun insertOutbox(row: TrainPingOutboxEntity): Long

    @Query("SELECT * FROM train_ping_outbox ORDER BY id ASC LIMIT :limit")
    suspend fun oldestBatch(limit: Int): List<TrainPingOutboxEntity>

    @Query("DELETE FROM train_ping_outbox WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM train_ping_outbox")
    suspend fun outboxCount(): Int

    /** Strip optional GPS data from queued rows without discarding Cell-ID observations. */
    @Query("UPDATE train_ping_outbox SET latitude_e4 = NULL, longitude_e4 = NULL WHERE latitude_e4 IS NOT NULL OR longitude_e4 IS NOT NULL")
    suspend fun stripGpsCoordinates()

    @Query("DELETE FROM train_ping_outbox WHERE observed_at_ms < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query(
        """
        DELETE FROM train_ping_outbox
        WHERE id NOT IN (
            SELECT id FROM train_ping_outbox
            ORDER BY id DESC
            LIMIT :maxRows
        )
        """
    )
    suspend fun retainNewest(maxRows: Int)

    @Query("DELETE FROM train_ping_outbox")
    suspend fun clearOutbox()
}
