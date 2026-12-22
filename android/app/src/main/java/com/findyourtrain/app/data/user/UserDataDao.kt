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

    @Query("UPDATE saved_pnrs SET is_pinned = :pinned WHERE pnr_number = :pnrNumber")
    suspend fun setPinned(pnrNumber: String, pinned: Boolean)

    @Query("UPDATE saved_pnrs SET last_status = :status, last_checked_at = :checkedAt WHERE pnr_number = :pnrNumber")
    suspend fun updateStatus(pnrNumber: String, status: String, checkedAt: Long)

    @Query("DELETE FROM saved_pnrs WHERE pnr_number = :pnrNumber")
    suspend fun deletePnr(pnrNumber: String)

    @Query("SELECT * FROM saved_live_trains WHERE is_completed = 0 ORDER BY last_opened_at DESC")
    fun observeActiveLiveTrains(): Flow<List<SavedLiveTrainEntity>>

    @Query(
        """
        INSERT INTO saved_live_trains (train_no, added_at, last_opened_at, is_completed)
        VALUES (:trainNo, :nowMs, :nowMs, 0)
        ON CONFLICT(train_no) DO UPDATE SET
            last_opened_at = excluded.last_opened_at,
            is_completed = 0
        """
    )
    suspend fun saveActiveLiveTrain(trainNo: Int, nowMs: Long)

    @Query("UPDATE saved_live_trains SET is_completed = 1 WHERE train_no = :trainNo")
    suspend fun markLiveTrainComplete(trainNo: Int)

    @Query("DELETE FROM saved_live_trains WHERE train_no = :trainNo")
    suspend fun removeLiveTrain(trainNo: Int)

    @Query("SELECT * FROM recent_searches ORDER BY searched_at DESC LIMIT 8")
    fun observeRecentSearches(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecentSearch(entry: RecentSearchEntity)

    @Query("DELETE FROM saved_pnrs")
    suspend fun clearAllPnrs()

    @Query("DELETE FROM recent_searches")
    suspend fun clearRecentSearches()
}
