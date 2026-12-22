package com.findyourtrain.app.data.pings

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/** Local-only upload queue: no PNR, station, route or saved-journey attributes. */
@Entity(
    tableName = "train_ping_outbox",
    indices = [Index(value = ["observed_at_ms"], name = "idx_train_ping_outbox_time")]
)
data class TrainPingOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "client_ping_id") val clientPingId: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "train_no") val trainNo: String,
    @ColumnInfo(name = "cid") val cid: Int,
    @ColumnInfo(name = "lac") val lac: Int,
    @ColumnInfo(name = "mnc") val mnc: Int,
    @ColumnInfo(name = "observed_at_ms") val observedAtMs: Long,
    @ColumnInfo(name = "latitude_e4") val latitudeE4: Int? = null,
    @ColumnInfo(name = "longitude_e4") val longitudeE4: Int? = null
)

@Entity(tableName = "train_ping_observation_state", primaryKeys = ["train_no"])
data class TrainPingObservationStateEntity(
    @ColumnInfo(name = "train_no") val trainNo: String,
    @ColumnInfo(name = "last_cid") val lastCid: Int? = null,
    @ColumnInfo(name = "last_lac") val lastLac: Int? = null,
    @ColumnInfo(name = "last_mnc") val lastMnc: Int? = null,
    @ColumnInfo(name = "seen_count") val seenCount: Int = 0,
    @ColumnInfo(name = "last_seen_epoch") val lastSeenEpoch: Long = 0L,
    @ColumnInfo(name = "last_enqueued_at_ms") val lastEnqueuedAtMs: Long = 0L,
    @ColumnInfo(name = "last_latitude_e4") val lastLatitudeE4: Int? = null,
    @ColumnInfo(name = "last_longitude_e4") val lastLongitudeE4: Int? = null,
    @ColumnInfo(name = "hour_window_start_ms") val hourWindowStartMs: Long = 0L,
    @ColumnInfo(name = "hour_count") val hourCount: Int = 0,
    @ColumnInfo(name = "trip_count") val tripCount: Int = 0
)
