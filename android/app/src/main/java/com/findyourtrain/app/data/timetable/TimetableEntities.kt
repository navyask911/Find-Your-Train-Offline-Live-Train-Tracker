package com.findyourtrain.app.data.timetable

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "stations")
data class StationEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "code") val code: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "lat") val lat: Double,
    @ColumnInfo(name = "lon") val lon: Double
)

@Entity(tableName = "trains")
data class TrainEntity(
    @PrimaryKey @ColumnInfo(name = "train_no") val trainNo: Int,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "run_days") val runDays: Int, // 7-bit bitmask: Mon=1 ... Sun=64
    @ColumnInfo(name = "type") val type: String?, // EXP, SF, MEMU, LOCAL, SHATABDI, VB
    @ColumnInfo(name = "previous_train_no") val previousTrainNo: Int? = null
)

@Entity(
    tableName = "train_aliases",
    indices = [Index(value = ["canonical_train_no"], name = "idx_train_aliases_canonical")]
)
data class TrainAliasEntity(
    @PrimaryKey @ColumnInfo(name = "alias_train_no") val aliasTrainNo: Int,
    @ColumnInfo(name = "canonical_train_no") val canonicalTrainNo: Int,
    @ColumnInfo(name = "effective_from") val effectiveFrom: String?,
    @ColumnInfo(name = "effective_to") val effectiveTo: String?,
    @ColumnInfo(name = "source_url") val sourceUrl: String
)

@Entity(
    tableName = "schedules",
    primaryKeys = ["train_no", "stop_seq"]
)
data class ScheduleStopEntity(
    @ColumnInfo(name = "train_no") val trainNo: Int,
    @ColumnInfo(name = "station_id") val stationId: Int,
    @ColumnInfo(name = "stop_seq") val stopSeq: Int,
    @ColumnInfo(name = "arrival_min") val arrivalMin: Int, // Minutes since midnight (offset)
    @ColumnInfo(name = "departure_min") val departureMin: Int,
    @ColumnInfo(name = "distance_km") val distanceKm: Double,
    @ColumnInfo(name = "platform_hint") val platformHint: String?
)

@Entity(tableName = "coach_layouts")
data class CoachLayoutEntity(
    @PrimaryKey @ColumnInfo(name = "train_no") val trainNo: Int,
    @ColumnInfo(name = "composition") val composition: String // e.g. 'ENG,GEN,S1,S2,B1,A1,GEN'
)

@Entity(
    tableName = "platform_data",
    primaryKeys = ["train_no", "station_code"]
)
data class PlatformDataEntity(
    @ColumnInfo(name = "train_no") val trainNo: Int,
    @ColumnInfo(name = "station_code") val stationCode: String,
    @ColumnInfo(name = "platform_no") val platformNo: String, // e.g. '3', '7A', '8+'
    @ColumnInfo(name = "source") val source: String, // 'OSM', 'USER_CONFIRMED', 'ESTIMATED'
    @ColumnInfo(name = "confidence_count") val confidenceCount: Int = 1,
    @ColumnInfo(name = "last_verified_at") val lastVerifiedAt: Long? = null
)

data class RouteMatchRow(
    @ColumnInfo(name = "train_no") val trainNo: Int,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "type") val type: String?,
    @ColumnInfo(name = "run_days") val runDays: Int,
    @ColumnInfo(name = "from_code") val fromCode: String,
    @ColumnInfo(name = "to_code") val toCode: String,
    @ColumnInfo(name = "departure_min") val departureMin: Int,
    @ColumnInfo(name = "arrival_min") val arrivalMin: Int,
    @ColumnInfo(name = "distance_km") val distanceKm: Double,
    @ColumnInfo(name = "intermediate_stops") val intermediateStops: Int
)

data class StopWithStationRow(
    @ColumnInfo(name = "stop_seq") val stopSeq: Int,
    @ColumnInfo(name = "station_code") val stationCode: String,
    @ColumnInfo(name = "station_name") val stationName: String,
    @ColumnInfo(name = "arrival_min") val arrivalMin: Int,
    @ColumnInfo(name = "departure_min") val departureMin: Int,
    @ColumnInfo(name = "distance_km") val distanceKm: Double,
    @ColumnInfo(name = "platform_hint") val platformHint: String?,
    @ColumnInfo(name = "station_lat") val stationLat: Double,
    @ColumnInfo(name = "station_lon") val stationLon: Double,
    @ColumnInfo(name = "platform_no") val platformNo: String?,
    @ColumnInfo(name = "platform_source") val platformSource: String?,
    @ColumnInfo(name = "confidence_count") val confidenceCount: Int?,
    @ColumnInfo(name = "last_verified_at") val lastVerifiedAt: Long?
)
