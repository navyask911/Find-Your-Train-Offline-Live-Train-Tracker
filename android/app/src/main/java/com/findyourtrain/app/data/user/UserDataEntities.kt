package com.findyourtrain.app.data.user

import androidx.room.ColumnInfo
import androidx.room.Entity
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
