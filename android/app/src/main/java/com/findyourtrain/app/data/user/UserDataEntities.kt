package com.findyourtrain.app.data.user

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "saved_pnrs")
data class SavedPnrEntity(
    @PrimaryKey @ColumnInfo(name = "pnr_number") val pnrNumber: String, // 10-digit PNR
    @ColumnInfo(name = "label") val label: String?,
    @ColumnInfo(name = "train_no") val trainNo: Int?,
    @ColumnInfo(name = "journey_date") val journeyDate: Long, // Epoch millis (used for 48h auto-archiving)
    @ColumnInfo(name = "from_station") val fromStation: String?,
    @ColumnInfo(name = "to_station") val toStation: String?,
    @ColumnInfo(name = "last_status") val lastStatus: String?,
    @ColumnInfo(name = "last_checked_at") val lastCheckedAt: Long?,
    @ColumnInfo(name = "is_pinned") val isPinned: Boolean = false
)

@Entity(tableName = "recent_searches")
data class RecentSearchEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    @ColumnInfo(name = "query_type") val queryType: String, // 'TRAIN' or 'ROUTE'
    @ColumnInfo(name = "query_value") val queryValue: String, // '12627' or 'SBC-MYS'
    @ColumnInfo(name = "searched_at") val searchedAt: Long
)


@Entity(tableName = "saved_live_trains")
data class SavedLiveTrainEntity(
    @PrimaryKey @ColumnInfo(name = "train_no") val trainNo: Int,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_opened_at") val lastOpenedAt: Long,
    @ColumnInfo(name = "is_completed") val isCompleted: Boolean = false
)


@Entity(
    tableName = "learned_towers",
    indices = [
        Index(
            value = ["cell_id", "lac", "mnc", "mcc"],
            unique = true,
            name = "idx_learned_towers_identity"
        ),
        Index(value = ["cell_id", "lac"], name = "idx_learned_towers_cell_lac")
    ]
)
data class LearnedTowerEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "cell_id") val cellId: Long,
    @ColumnInfo(name = "lac") val lac: Int,
    @ColumnInfo(name = "mnc") val mnc: Int,
    @ColumnInfo(name = "mcc") val mcc: Int,
    @ColumnInfo(name = "lat") val latitude: Double?,
    @ColumnInfo(name = "lon") val longitude: Double?,
    @ColumnInfo(name = "accuracy_m") val accuracyMeters: Double?,
    @ColumnInfo(name = "first_seen_ms") val firstSeenMs: Long,
    @ColumnInfo(name = "last_seen_ms") val lastSeenMs: Long,
    @ColumnInfo(name = "seen_count") val seenCount: Int = 1
)
