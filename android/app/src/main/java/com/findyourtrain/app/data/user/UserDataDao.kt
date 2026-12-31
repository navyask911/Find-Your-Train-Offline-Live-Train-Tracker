package com.findyourtrain.app.data.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDataDao {

    // Active PNRs: journey_date is newer than (now - 48h)
    @Query(
        """
        SELECT * FROM saved_pnrs
        WHERE journey_date >= :archiveCutoffMs
        ORDER BY is_pinned DESC, journey_date ASC
        """
    )
    fun observeActivePnrs(archiveCutoffMs: Long): Flow<List<SavedPnrEntity>>

    // Auto-archived Past Trips: older than 48h past journey_date
    @Query(
        """
        SELECT * FROM saved_pnrs
        WHERE journey_date < :archiveCutoffMs
        ORDER BY journey_date DESC
        """
    )
    fun observePastPnrs(archiveCutoffMs: Long): Flow<List<SavedPnrEntity>>

    @Query("SELECT * FROM saved_pnrs ORDER BY is_pinned DESC, journey_date ASC")
    fun observeAllPnrs(): Flow<List<SavedPnrEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPnr(pnr: SavedPnrEntity)

    @Query("SELECT pnr_number FROM saved_pnrs")
    suspend fun getAllPnrNumbers(): List<String>

    @Query("SELECT * FROM saved_pnrs WHERE pnr_number = :pnrNumber LIMIT 1")
    suspend fun getPnr(pnrNumber: String): SavedPnrEntity?

    @Query("UPDATE saved_pnrs SET is_pinned = :pinned WHERE pnr_number = :pnrNumber")
    suspend fun setPinned(pnrNumber: String, pinned: Boolean)

    @Query("UPDATE saved_pnrs SET last_status = :status, last_checked_at = :checkedAt WHERE pnr_number = :pnrNumber")
    suspend fun updateStatus(pnrNumber: String, status: String, checkedAt: Long)

    @Query("DELETE FROM saved_pnrs WHERE pnr_number = :pnrNumber")
    suspend fun deletePnr(pnrNumber: String)

    @Query("SELECT * FROM saved_live_trains WHERE is_completed = 0 ORDER BY last_opened_at DESC")
    fun observeActiveLiveTrains(): Flow<List<SavedLiveTrainEntity>>

    @Query("SELECT * FROM saved_live_trains WHERE train_no = :trainNo LIMIT 1")
    suspend fun getSavedLiveTrain(trainNo: Int): SavedLiveTrainEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedLiveTrain(train: SavedLiveTrainEntity)

    @Query("UPDATE saved_live_trains SET is_completed = 1 WHERE train_no = :trainNo")
    suspend fun markLiveTrainComplete(trainNo: Int)

    @Query("DELETE FROM saved_live_trains WHERE train_no = :trainNo")
    suspend fun removeLiveTrain(trainNo: Int)

    @Query("SELECT * FROM recent_searches ORDER BY searched_at DESC LIMIT 8")
    fun observeRecentSearches(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecentSearch(entry: RecentSearchEntity)

    @Query(
        """
        SELECT * FROM learned_towers
        WHERE cell_id = :cellId AND lac = :lac AND mnc = :mnc AND mcc = :mcc
        LIMIT 1
        """
    )
    suspend fun getLearnedTower(cellId: Long, lac: Int, mnc: Int, mcc: Int): LearnedTowerEntity?

    @Query(
        """
        INSERT INTO learned_towers (
            cell_id, lac, mnc, mcc, lat, lon, accuracy_m,
            first_seen_ms, last_seen_ms, seen_count
        )
        VALUES (
            :cellId, :lac, :mnc, :mcc, :latitude, :longitude, :accuracyMeters,
            :observedAtMs, :observedAtMs, :seenCount
        )
        ON CONFLICT(cell_id, lac, mnc, mcc) DO UPDATE SET
            lat = COALESCE(excluded.lat, learned_towers.lat),
            lon = COALESCE(excluded.lon, learned_towers.lon),
            accuracy_m = COALESCE(excluded.accuracy_m, learned_towers.accuracy_m),
            last_seen_ms = MAX(learned_towers.last_seen_ms, excluded.last_seen_ms),
            seen_count = learned_towers.seen_count + excluded.seen_count
        """
    )
    suspend fun upsertLearnedTower(
        cellId: Long,
        lac: Int,
        mnc: Int,
        mcc: Int,
        latitude: Double?,
        longitude: Double?,
        accuracyMeters: Double?,
        observedAtMs: Long,
        seenCount: Int
    )

    @Query("SELECT COUNT(*) FROM learned_towers")
    suspend fun getLearnedTowerCount(): Int

    @Query("SELECT MAX(last_seen_ms) FROM learned_towers")
    suspend fun getLastLearnedTowerTimestamp(): Long?

    @Query("SELECT * FROM learned_towers ORDER BY last_seen_ms DESC, id DESC")
    suspend fun getAllLearnedTowers(): List<LearnedTowerEntity>

    @Query("DELETE FROM learned_towers")
    suspend fun clearLearnedTowers()

    @Query("DELETE FROM saved_pnrs")
    suspend fun clearAllPnrs()

    @Query("DELETE FROM recent_searches")
    suspend fun clearRecentSearches()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrainObservation(observation: TrainObservationEntity)

    @Query(
        """
        SELECT * FROM train_observations
        WHERE train_no = :trainNo
          AND (days_of_run & :dayBit) != 0
        ORDER BY stop_sequence ASC, recorded_at_ms DESC
        """
    )
    suspend fun getTrainObservationsForDay(trainNo: Int, dayBit: Int): List<TrainObservationEntity>

    @Query(
        """
        SELECT * FROM train_observations
        WHERE train_no = :trainNo
        ORDER BY recorded_at_ms DESC
        """
    )
    suspend fun getTrainObservations(trainNo: Int): List<TrainObservationEntity>

    @Query("DELETE FROM train_observations WHERE train_no = :trainNo")
    suspend fun clearTrainObservations(trainNo: Int)

    @Query("SELECT COUNT(*) FROM train_observations")
    suspend fun countTrainObservations(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMissingTrain(entry: MissingTrainQueueEntity)

    @Query("SELECT * FROM missing_train_queue WHERE train_no = :trainNo LIMIT 1")
    suspend fun getMissingTrain(trainNo: Int): MissingTrainQueueEntity?

    @Query(
        """
        UPDATE missing_train_queue
        SET nearby_station_code = :stationCode, updated_at_ms = :updatedAtMs
        WHERE train_no = :trainNo AND status = 'PENDING_ENRICHMENT'
        """
    )
    suspend fun updateMissingTrainNearbyStation(trainNo: Int, stationCode: String, updatedAtMs: Long)

    @Query(
        "SELECT * FROM missing_train_queue WHERE status = 'PENDING_ENRICHMENT' ORDER BY recorded_at_ms ASC LIMIT :limit"
    )
    suspend fun getPendingMissingTrains(limit: Int = 50): List<MissingTrainQueueEntity>

    @Query(
        "UPDATE missing_train_queue SET status = :status, updated_at_ms = :updatedAtMs WHERE train_no = :trainNo"
    )
    suspend fun updateMissingTrainStatus(trainNo: Int, status: String, updatedAtMs: Long)

    @Query("SELECT COUNT(*) FROM missing_train_queue WHERE status = 'PENDING_ENRICHMENT'")
    suspend fun countPendingMissingTrains(): Int
}
